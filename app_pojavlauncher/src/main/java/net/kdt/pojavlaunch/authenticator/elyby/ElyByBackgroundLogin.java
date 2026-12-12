package net.kdt.pojavlaunch.authenticator.elyby;

import static net.kdt.pojavlaunch.PojavApplication.sExecutorService;

import android.util.Log;

import androidx.annotation.Nullable;

import com.kdt.mcgui.ProgressLayout;

import net.kdt.pojavlaunch.BuildConfig;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.authenticator.listener.DoneListener;
import net.kdt.pojavlaunch.authenticator.listener.ErrorListener;
import net.kdt.pojavlaunch.authenticator.listener.ProgressListener;
import net.kdt.pojavlaunch.value.MinecraftAccount;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class ElyByBackgroundLogin {
    private static final String TOKEN_URL = "https://account.ely.by/api/oauth2/v1/token";
    private static final String ACCOUNT_INFO_URL = "https://account.ely.by/api/account/v1/info";
    public static final String REDIRECT_URI = "http://127.0.0.1:43210/callback";

    private final String mAuthCode;
    private final String mCodeVerifier;
    private final MinecraftAccount mAccountToRefresh;

    public ElyByBackgroundLogin(String authCode, String codeVerifier) {
        mAuthCode = authCode;
        mCodeVerifier = codeVerifier;
        mAccountToRefresh = null;
    }

    public ElyByBackgroundLogin(MinecraftAccount accountToRefresh) {
        mAuthCode = null;
        mCodeVerifier = null;
        mAccountToRefresh = accountToRefresh;
    }

    public void performLogin(@Nullable ProgressListener progressListener,
                             @Nullable DoneListener doneListener,
                             @Nullable ErrorListener errorListener) {
        if (mAccountToRefresh != null) ElyByDiagnostics.beginAttempt("refresh_token");
        ElyByDiagnostics.record("login_worker", "started");
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE_ELYBY, 0);
        sExecutorService.execute(() -> {
            try {
                notifyProgress(progressListener, 1);
                ElyByDiagnostics.record("token_exchange", "started");
                JSONObject token = exchangeToken();
                ElyByDiagnostics.record("token_exchange", "succeeded");
                notifyProgress(progressListener, 2);

                String accessToken = token.getString("access_token");
                String refreshToken = token.optString("refresh_token", "");
                if ((refreshToken.isEmpty() || "null".equals(refreshToken)) && mAccountToRefresh != null) {
                    refreshToken = mAccountToRefresh.elyByRefreshToken;
                }
                if (refreshToken.isEmpty() || "0".equals(refreshToken) || "null".equals(refreshToken)) {
                    throw new IOException("Ely.by did not return a refresh token");
                }
                long expiresIn = token.optLong("expires_in", 0);
                if (expiresIn <= 0) {
                    throw new IOException("Ely.by returned an invalid token lifetime");
                }
                ElyByDiagnostics.record("token_response", "access_token_present=true; refresh_token_present=true; expires_in_valid=true");

                ElyByDiagnostics.record("account_info", "request_started");
                JSONObject accountInfo = requestAccountInfo(accessToken);
                notifyProgress(progressListener, 3);
                String username = accountInfo.getString("username");
                String profileId = accountInfo.getString("uuid");
                String accountKey = ElyByOAuthUtils.accountKey(profileId);
                ElyByDiagnostics.record("account_info", "succeeded; username_present="
                        + !username.isEmpty() + "; profile_id_present=" + !profileId.isEmpty());

                MinecraftAccount account = mAccountToRefresh == null
                        ? MinecraftAccount.load(accountKey) : mAccountToRefresh;
                if (account == null) account = new MinecraftAccount();

                account.accountKey = accountKey;
                account.authType = "elyby";
                account.isMicrosoft = false;
                account.username = username;
                account.profileId = profileId;
                account.accessToken = accessToken;
                account.elyByRefreshToken = refreshToken;
                account.expiresAt = System.currentTimeMillis() + expiresIn * 1000L;
                account.updateElyBySkinFace();
                notifyProgress(progressListener, 4);
                ElyByDiagnostics.record("account_save", "started");
                account.save();
                ElyByDiagnostics.record("account_save", "succeeded");
                notifyProgress(progressListener, 5);

                if (doneListener != null) {
                    MinecraftAccount completedAccount = account;
                    ElyByDiagnostics.record("login_complete", "success_callback_scheduled");
                    Tools.runOnUiThread(() -> {
                        ElyByDiagnostics.record("login_complete", "success_callback_invoked");
                        doneListener.onLoginDone(completedAccount);
                    });
                } else {
                    ElyByDiagnostics.record("login_complete", "no_success_callback");
                }
            } catch (Exception e) {
                ElyByDiagnostics.record("failure", "exception_type=" + e.getClass().getSimpleName());
                Log.e("ElyByLogin", "Ely.by authentication failed", e);
                if (errorListener != null) {
                    Tools.runOnUiThread(() -> errorListener.onLoginError(e));
                }
            } finally {
                ProgressLayout.clearProgress(ProgressLayout.AUTHENTICATE_ELYBY);
            }
        });
    }

    private JSONObject exchangeToken() throws IOException, JSONException {
        String clientId = BuildConfig.ELYBY_CLIENT_ID.trim();
        if (clientId.isEmpty()) throw new IOException("Ely.by client ID is not configured");

        String form;
        if (mAccountToRefresh != null) {
            form = formData(
                    "client_id", clientId,
                    "grant_type", "refresh_token",
                    "refresh_token", mAccountToRefresh.elyByRefreshToken);
        } else {
            form = formData(
                    "client_id", clientId,
                    "grant_type", "authorization_code",
                    "code", mAuthCode,
                    "redirect_uri", REDIRECT_URI,
                    "code_verifier", mCodeVerifier);
        }
        return postForm(TOKEN_URL, form);
    }

    private JSONObject requestAccountInfo(String accessToken) throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(ACCOUNT_INFO_URL).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Authorization", "Bearer " + accessToken);
        try {
            int status = connection.getResponseCode();
            ElyByDiagnostics.record("account_info_http", "status=" + status);
            String body = readBody(connection, status);
            if (status < 200 || status >= 300) {
                throw responseError(status, body);
            }
            return new JSONObject(body);
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject postForm(String endpoint, String form) throws IOException, JSONException {
        HttpURLConnection connection = (HttpURLConnection) new URL(endpoint).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        connection.setRequestMethod("POST");
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
        connection.setDoOutput(true);
        try {
            try (OutputStream output = connection.getOutputStream()) {
                output.write(form.getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            ElyByDiagnostics.record("token_http", "status=" + status);
            String body = readBody(connection, status);
            if (status < 200 || status >= 300) {
                throw responseError(status, body);
            }
            return new JSONObject(body);
        } finally {
            connection.disconnect();
        }
    }

    private static String readBody(HttpURLConnection connection, int status) throws IOException {
        InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
        if (stream == null) return "";
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) body.append(line);
        }
        return body.toString();
    }

    private static IOException responseError(int status, String body) {
        String message = "HTTP " + status;
        try {
            JSONObject response = new JSONObject(body);
            String error = response.optString("error", "");
            if (error.matches("[A-Za-z0-9._-]{1,80}")) {
                ElyByDiagnostics.record("oauth_error", "type=" + error + "; status=" + status);
            }
            message = response.optString("error_description", response.optString("error", message));
        } catch (JSONException ignored) {
            if (!body.isEmpty()) message += ": " + body;
        }
        return new IOException(message);
    }

    private static String formData(String... pairs) throws IOException {
        StringBuilder form = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (form.length() > 0) form.append('&');
            form.append(URLEncoder.encode(pairs[i], StandardCharsets.UTF_8.name()))
                    .append('=')
                    .append(URLEncoder.encode(pairs[i + 1], StandardCharsets.UTF_8.name()));
        }
        return form.toString();
    }

    private static void notifyProgress(@Nullable ProgressListener listener, int step) {
        if (listener != null) {
            Tools.runOnUiThread(() -> listener.onLoginProgress(step));
        }
        ProgressLayout.setProgress(ProgressLayout.AUTHENTICATE_ELYBY, step * 20);
    }
}
