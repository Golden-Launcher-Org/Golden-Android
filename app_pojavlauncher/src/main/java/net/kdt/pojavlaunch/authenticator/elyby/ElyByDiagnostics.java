package net.kdt.pojavlaunch.authenticator.elyby;

import android.os.Build;

import net.kdt.pojavlaunch.BuildConfig;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class ElyByDiagnostics {
    private static final StringBuilder REPORT = new StringBuilder();

    private ElyByDiagnostics() {}

    public static synchronized void beginAttempt(String flow) {
        REPORT.setLength(0);
        REPORT.append("Golden Launcher Ely.by diagnostics\n")
                .append("App version: ").append(BuildConfig.VERSION_NAME).append('\n')
                .append("Android API: ").append(Build.VERSION.SDK_INT).append('\n')
                .append("Client ID configured: ").append(!BuildConfig.ELYBY_CLIENT_ID.trim().isEmpty()).append('\n')
                .append("Redirect URI: ").append(ElyByBackgroundLogin.REDIRECT_URI).append('\n');
        record("attempt_started", "flow=" + flow);
    }

    public static synchronized void ensureAttempt(String flow) {
        if (REPORT.length() == 0) beginAttempt(flow);
    }

    public static synchronized void record(String stage, String detail) {
        if (REPORT.length() == 0) beginAttempt("unknown");
        String timestamp = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT)
                .format(new Date());
        REPORT.append(timestamp).append(' ')
                .append(stage).append(": ")
                .append(detail).append('\n');
    }

    public static synchronized String getReport() {
        if (REPORT.length() == 0) {
            return "No Ely.by login diagnostics captured yet. Start an Ely.by login, then share this report.";
        }
        return REPORT.toString();
    }
}
