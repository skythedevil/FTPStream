package com.ftpstream;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import com.google.android.material.button.MaterialButton;

import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPReply;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SettingsActivity - lets the user configure their FTP server.
 * Has a "Test Connection" button to verify the settings work.
 */
public class SettingsActivity extends AppCompatActivity {

    private EditText etHost, etPort, etUser, etPass, etPath;
    private Spinner  spinnerType;
    private CheckBox cbPassive;
    private TextView tvConnectionStatus;

    private FtpConfig config;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("FTP Server Settings");
        }

        config = new FtpConfig(this);
        setupViews();
        loadSavedSettings();
    }

    private void setupViews() {
        etHost   = findViewById(R.id.et_host);
        etPort   = findViewById(R.id.et_port);
        etUser   = findViewById(R.id.et_user);
        etPass   = findViewById(R.id.et_pass);
        etPath   = findViewById(R.id.et_path);
        spinnerType = findViewById(R.id.spinner_type);
        cbPassive   = findViewById(R.id.cb_passive);
        tvConnectionStatus = findViewById(R.id.tv_connection_status);

        // FTP type dropdown
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_item, new String[]{"FTP", "SFTP"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerType.setAdapter(adapter);

        MaterialButton btnSave = findViewById(R.id.btn_save);
        MaterialButton btnTest = findViewById(R.id.btn_test);

        btnSave.setOnClickListener(v -> saveSettings());
        btnTest.setOnClickListener(v -> testConnection());
    }

    private void loadSavedSettings() {
        etHost.setText(config.getHost());
        etPort.setText(String.valueOf(config.getPort()));
        etUser.setText(config.getUser());
        etPass.setText(config.getPass());
        etPath.setText(config.getPath());
        cbPassive.setChecked(config.isPassive());

        // Set spinner to saved type
        String type = config.getType();
        spinnerType.setSelection(type.equals("SFTP") ? 1 : 0);
    }

    private void saveSettings() {
        String host = etHost.getText().toString().trim();
        String portStr = etPort.getText().toString().trim();
        String user = etUser.getText().toString().trim();
        String pass = etPass.getText().toString();
        String path = etPath.getText().toString().trim();
        String type = spinnerType.getSelectedItem().toString();
        boolean passive = cbPassive.isChecked();

        // Validation
        if (host.isEmpty()) {
            etHost.setError("Host is required");
            return;
        }
        if (user.isEmpty()) {
            etUser.setError("Username is required");
            return;
        }

        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            port = type.equals("SFTP") ? 22 : 21;
        }

        if (path.isEmpty()) path = "/";

        config.save(host, port, user, pass, path, type, passive);
        Toast.makeText(this, "Settings saved!", Toast.LENGTH_SHORT).show();
    }

    private void testConnection() {
        // First save current values
        saveSettings();

        tvConnectionStatus.setVisibility(View.VISIBLE);
        tvConnectionStatus.setText("Testing connection...");
        tvConnectionStatus.setTextColor(getColor(android.R.color.darker_gray));

        String type = spinnerType.getSelectedItem().toString();

        if (type.equals("SFTP")) {
            tvConnectionStatus.setText("⚠ SFTP test not supported yet. Try FTP first.");
            return;
        }

        executor.submit(() -> {
            FTPClient ftp = new FTPClient();
            ftp.setConnectTimeout(15000);
            String result;
            boolean success = false;

            try {
                ftp.connect(config.getHost(), config.getPort());
                int reply = ftp.getReplyCode();

                if (!FTPReply.isPositiveCompletion(reply)) {
                    result = "✗ Connection refused by server (code: " + reply + ")";
                } else if (!ftp.login(config.getUser(), config.getPass())) {
                    result = "✗ Login failed. Check username and password.";
                } else {
                    ftp.enterLocalPassiveMode();
                    String[] dirs = ftp.listNames(config.getPath());
                    ftp.logout();
                    result = "✓ Connected successfully! Path accessible.";
                    success = true;
                }
            } catch (Exception e) {
                result = "✗ Error: " + e.getMessage();
            } finally {
                try { ftp.disconnect(); } catch (Exception ignored) {}
            }

            final String finalResult = result;
            final boolean finalSuccess = success;
            runOnUiThread(() -> {
                tvConnectionStatus.setText(finalResult);
                tvConnectionStatus.setTextColor(getColor(
                    finalSuccess ? android.R.color.holo_green_dark
                                 : android.R.color.holo_red_dark));
            });
        });
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
