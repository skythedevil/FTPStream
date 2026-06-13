package com.ftpstream;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * FtpConfig - Reads and saves FTP server settings.
 * Settings are stored in SharedPreferences (permanent storage on the phone).
 */
public class FtpConfig {

    private static final String PREFS_NAME = "ftp_settings";
    private static final String KEY_HOST    = "ftp_host";
    private static final String KEY_PORT    = "ftp_port";
    private static final String KEY_USER    = "ftp_user";
    private static final String KEY_PASS    = "ftp_pass";
    private static final String KEY_PATH    = "ftp_path";
    private static final String KEY_TYPE    = "ftp_type"; // "FTP" or "SFTP"
    private static final String KEY_PASSIVE = "ftp_passive";

    private final SharedPreferences prefs;

    public FtpConfig(Context context) {
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    // ---- Getters ----

    public String getHost()    { return prefs.getString(KEY_HOST, ""); }
    public int    getPort()    { return prefs.getInt(KEY_PORT, 21); }
    public String getUser()    { return prefs.getString(KEY_USER, ""); }
    public String getPass()    { return prefs.getString(KEY_PASS, ""); }
    public String getPath()    { return prefs.getString(KEY_PATH, "/"); }
    public String getType()    { return prefs.getString(KEY_TYPE, "FTP"); }
    public boolean isPassive() { return prefs.getBoolean(KEY_PASSIVE, true); }

    // ---- Setters ----

    public void save(String host, int port, String user, String pass,
                     String path, String type, boolean passive) {
        prefs.edit()
            .putString(KEY_HOST, host.trim())
            .putInt(KEY_PORT, port)
            .putString(KEY_USER, user.trim())
            .putString(KEY_PASS, pass)
            .putString(KEY_PATH, path.trim())
            .putString(KEY_TYPE, type)
            .putBoolean(KEY_PASSIVE, passive)
            .apply();
    }

    // ---- Validation ----

    /** Returns true if the FTP server has been configured. */
    public boolean isConfigured() {
        String host = getHost();
        String user = getUser();
        return host != null && !host.isEmpty()
            && user != null && !user.isEmpty();
    }

    /** Returns a human-readable summary like "ftp.myserver.com:21" */
    public String getSummary() {
        return getHost() + ":" + getPort() + getPath();
    }
}
