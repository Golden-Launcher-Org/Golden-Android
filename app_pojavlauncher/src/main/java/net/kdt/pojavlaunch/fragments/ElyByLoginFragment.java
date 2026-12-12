package net.kdt.pojavlaunch.fragments;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.kdt.pojavlaunch.BuildConfig;
import net.kdt.pojavlaunch.R;
import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.authenticator.elyby.ElyByBackgroundLogin;
import net.kdt.pojavlaunch.authenticator.elyby.ElyByDiagnostics;
import net.kdt.pojavlaunch.authenticator.elyby.ElyByOAuthUtils;
import net.kdt.pojavlaunch.extra.ExtraConstants;
import net.kdt.pojavlaunch.extra.ExtraCore;

public class ElyByLoginFragment extends Fragment {
    public static final String TAG = "ELYBY_LOGIN_FRAGMENT";
    private static final String SAVED_STATE = "elyby_oauth_state";
    private static final String SAVED_VERIFIER = "elyby_oauth_verifier";
    private static final String SAVED_CALLBACK_HANDLED = "elyby_oauth_callback_handled";

    private WebView mWebView;
    private String mState;
    private String mVerifier;
    private boolean mBlankClient;
    private boolean mCallbackHandled;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        mWebView = (WebView) inflater.inflate(R.layout.fragment_microsoft_login, container, false);
        configureWebView();
        if (savedInstanceState == null) {
            startNewSession();
        } else {
            mState = savedInstanceState.getString(SAVED_STATE);
            mVerifier = savedInstanceState.getString(SAVED_VERIFIER);
            mCallbackHandled = savedInstanceState.getBoolean(SAVED_CALLBACK_HANDLED);
            ElyByDiagnostics.ensureAttempt("authorization_code_restored");
            if (mWebView.restoreState(savedInstanceState) == null) startNewSession();
        }
        return mWebView;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings settings = mWebView.getSettings();
        settings.setJavaScriptEnabled(true);
        mWebView.setWebViewClient(new OAuthWebViewClient());
        mBlankClient = false;
    }

    private void startNewSession() {
        mCallbackHandled = false;
        ElyByDiagnostics.beginAttempt("authorization_code");
        mState = ElyByOAuthUtils.createState();
        mVerifier = ElyByOAuthUtils.createVerifier();
        Uri authorizationUri = Uri.parse("https://account.ely.by/oauth2/v1").buildUpon()
                .appendQueryParameter("client_id", BuildConfig.ELYBY_CLIENT_ID.trim())
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("redirect_uri", ElyByBackgroundLogin.REDIRECT_URI)
                .appendQueryParameter("scope", "account_info offline_access minecraft_server_session")
                .appendQueryParameter("state", mState)
                .appendQueryParameter("code_challenge", ElyByOAuthUtils.createChallenge(mVerifier))
                .appendQueryParameter("code_challenge_method", "S256")
                .build();
        ElyByDiagnostics.record("authorization_request",
                "started; response_type=code; pkce_method=S256; redirect_uri_configured=true");
        mWebView.loadUrl(authorizationUri.toString());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (mBlankClient) mWebView.setWebViewClient(new OAuthWebViewClient());
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putString(SAVED_STATE, mState);
        outState.putString(SAVED_VERIFIER, mVerifier);
        outState.putBoolean(SAVED_CALLBACK_HANDLED, mCallbackHandled);
        mWebView.setWebViewClient(new WebViewClient());
        mBlankClient = true;
        super.onSaveInstanceState(outState);
        mWebView.saveState(outState);
    }

    public boolean canGoBack() {
        return mWebView != null && mWebView.canGoBack();
    }

    public void goBack() {
        if (mWebView != null) mWebView.goBack();
    }

    private boolean handleUrl(String url) {
        Uri uri = Uri.parse(url);
        if (!"http".equals(uri.getScheme())
                || !"127.0.0.1".equals(uri.getHost())
                || uri.getPort() != 43210
                || !"/callback".equals(uri.getPath())) {
            return false;
        }
        if (mCallbackHandled) {
            ElyByDiagnostics.record("callback", "duplicate callback ignored");
            return true;
        }
        mCallbackHandled = true;

        String returnedState = uri.getQueryParameter("state");
        boolean stateMatches = !TextUtils.isEmpty(mState) && !TextUtils.isEmpty(returnedState)
                && TextUtils.equals(mState, returnedState);
        ElyByDiagnostics.record("callback", "received; state_matches=" + stateMatches);
        if (!stateMatches) {
            ElyByDiagnostics.record("callback_rejected", "reason=state_mismatch");
            Toast.makeText(requireContext(),
                    getString(R.string.elyby_oauth_error, "invalid authorization response"),
                    Toast.LENGTH_LONG).show();
            returnToLauncher();
            return true;
        }

        String error = uri.getQueryParameter("error");
        if (!TextUtils.isEmpty(error)) {
            String safeError = error.matches("[A-Za-z0-9._-]{1,80}") ? error : "unrecognized";
            ElyByDiagnostics.record("callback_rejected", "reason=oauth_error; type=" + safeError);
            String description = uri.getQueryParameter("error_description");
            Toast.makeText(requireContext(), getString(R.string.elyby_oauth_error,
                    TextUtils.isEmpty(description) ? error : description), Toast.LENGTH_LONG).show();
            returnToLauncher();
            return true;
        }

        String code = uri.getQueryParameter("code");
        if (TextUtils.isEmpty(code)) {
            ElyByDiagnostics.record("callback_rejected", "reason=authorization_code_missing");
            Toast.makeText(requireContext(),
                    getString(R.string.elyby_oauth_error, "invalid authorization response"),
                    Toast.LENGTH_LONG).show();
            returnToLauncher();
            return true;
        }

        ElyByDiagnostics.record("callback_dispatched", "authorization_code_present=true");
        ExtraCore.setValue(ExtraConstants.ELYBY_LOGIN_TODO, new String[] {code, mVerifier});
        returnToLauncher();
        return true;
    }

    private void returnToLauncher() {
        Fragment parent = getParentFragment();
        while (parent != null && !(parent instanceof MainMenuFragment)) {
            parent = parent.getParentFragment();
        }
        if (parent instanceof MainMenuFragment) {
            ((MainMenuFragment) parent).clearRightPane();
        } else {
            Tools.backToMainMenu(requireActivity());
        }
    }

    private class OAuthWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleUrl(url) || super.shouldOverrideUrlLoading(view, url);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, android.webkit.WebResourceRequest request) {
            return handleUrl(request.getUrl().toString()) || super.shouldOverrideUrlLoading(view, request);
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            Uri page = Uri.parse(url);
            if ("account.ely.by".equals(page.getHost())) {
                ElyByDiagnostics.record("webview_navigation", page.getPath());
            }
        }

        @Override
        public void onPageFinished(WebView view, String url) {}
    }
}
