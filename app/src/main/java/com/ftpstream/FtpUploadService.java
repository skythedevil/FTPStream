package com.ftpstream;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPReply;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * FtpUploadService - runs in the background.
 * Downloads a file from a URL and streams it directly to the FTP server.
 * The file is NOT saved fully on the phone — only a small buffer is used.
 */
public class FtpUploadService extends Service {

    private static final String TAG = "FtpUploadService";
    private static final String CHANNEL_ID = "ftp_transfer";
    private static final int NOTIF_ID = 1001;

    // Buffer size: 512 KB — small enough to save phone storage
    private static final int BUFFER_SIZE = 512 * 1024;

    private final IBinder binder = new LocalBinder();
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final List<TransferRecord> transfers = new ArrayList<>();
    private ProgressListener progressListener;

    // --- Binder so MainActivity can talk to this service ---

    public class LocalBinder extends Binder {
        public FtpUploadService getService() {
            return FtpUploadService.this;
        }
    }

    public interface ProgressListener {
        void onProgress(TransferRecord record);
        void onComplete(TransferRecord record);
        void onError(TransferRecord record, String error);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(NOTIF_ID, buildNotification("FTP Stream ready", null));
        return START_STICKY;
    }

    // --- Public API called from MainActivity ---

    public void setProgressListener(ProgressListener listener) {
        this.progressListener = listener;
    }

    public List<TransferRecord> getTransfers() {
        return transfers;
    }

    /**
     * Queue a new file transfer.
     * @param downloadUrl The URL to download from (e.g. MediaFire link)
     * @param fileName    The filename to save on the FTP server
     */
    public TransferRecord queueTransfer(String downloadUrl, String fileName) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        TransferRecord record = new TransferRecord(id, fileName, downloadUrl);
        transfers.add(0, record); // Add to top of list
        executor.submit(() -> runTransfer(record));
        return record;
    }

    // --- Core transfer logic ---

    private void runTransfer(TransferRecord record) {
        FtpConfig config = new FtpConfig(this);

        if (!config.isConfigured()) {
            failTransfer(record, "FTP server not configured. Please go to Settings.");
            return;
        }

        record.status = TransferRecord.Status.DOWNLOADING;
        notifyProgress(record);
        updateNotification("Downloading: " + record.fileName, record);

        OkHttpClient client = new OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .build();

        Request request = new Request.Builder()
            .url(record.sourceUrl)
            .header("User-Agent", "Mozilla/5.0 (Android; Mobile)")
            .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                failTransfer(record, "Download failed: HTTP " + response.code());
                return;
            }

            ResponseBody body = response.body();
            if (body == null) {
                failTransfer(record, "Empty response from server");
                return;
            }

            // Get file size if available
            record.fileSize = body.contentLength();

            // Now stream directly to FTP
            record.status = TransferRecord.Status.UPLOADING;
            notifyProgress(record);
            updateNotification("Uploading to FTP: " + record.fileName, record);

            streamToFtp(record, body.byteStream(), config);

        } catch (Exception e) {
            failTransfer(record, "Error: " + e.getMessage());
            Log.e(TAG, "Transfer failed", e);
        }
    }

    /**
     * Streams data from inputStream directly to FTP.
     * Uses only BUFFER_SIZE bytes of phone memory at a time.
     */
    private void streamToFtp(TransferRecord record, InputStream inputStream, FtpConfig config)
            throws IOException {

        FTPClient ftp = new FTPClient();
        ftp.setConnectTimeout(30000); // 30 second timeout
        ftp.setDataTimeout(60000);    // 60 second data timeout

        try {
            // Connect
            ftp.connect(config.getHost(), config.getPort());
            int reply = ftp.getReplyCode();
            if (!FTPReply.isPositiveCompletion(reply)) {
                throw new IOException("FTP connection refused: " + reply);
            }

            // Login
            if (!ftp.login(config.getUser(), config.getPass())) {
                throw new IOException("FTP login failed. Check username/password.");
            }

            // Setup transfer mode
            ftp.setFileType(FTP.BINARY_FILE_TYPE);
            if (config.isPassive()) {
                ftp.enterLocalPassiveMode();
            }

            // Navigate to upload folder
            String remotePath = config.getPath();
            if (!remotePath.endsWith("/")) remotePath += "/";
            String remoteFile = remotePath + record.fileName;

            // Open FTP output stream
            OutputStream ftpOut = ftp.storeFileStream(remoteFile);
            if (ftpOut == null) {
                throw new IOException("Cannot create file on FTP server: " + remoteFile
                    + " (Reply: " + ftp.getReplyString() + ")");
            }

            // Stream: read from URL → write to FTP
            byte[] buffer = new byte[BUFFER_SIZE];
            int bytesRead;
            record.transferred = 0;

            while ((bytesRead = inputStream.read(buffer)) != -1) {
                ftpOut.write(buffer, 0, bytesRead);
                record.transferred += bytesRead;
                notifyProgress(record);
                updateNotification("Uploading: " + record.fileName, record);
            }

            ftpOut.flush();
            ftpOut.close();

            // Complete the FTP transfer
            if (!ftp.completePendingCommand()) {
                throw new IOException("FTP transfer incomplete");
            }

            // Success!
            record.status = TransferRecord.Status.DONE;
            record.endTime = System.currentTimeMillis();
            notifyComplete(record);
            updateNotification("Done: " + record.fileName, null);

        } finally {
            try {
                ftp.logout();
                ftp.disconnect();
            } catch (IOException ignored) {}
        }
    }

    // --- Helpers ---

    private void failTransfer(TransferRecord record, String error) {
        record.status = TransferRecord.Status.FAILED;
        record.errorMsg = error;
        record.endTime = System.currentTimeMillis();
        notifyError(record, error);
        updateNotification("Failed: " + record.fileName, null);
    }

    private void notifyProgress(TransferRecord record) {
        if (progressListener != null) {
            progressListener.onProgress(record);
        }
    }

    private void notifyComplete(TransferRecord record) {
        if (progressListener != null) {
            progressListener.onComplete(record);
        }
    }

    private void notifyError(TransferRecord record, String error) {
        if (progressListener != null) {
            progressListener.onError(record, error);
        }
    }

    // --- Notification helpers ---

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "FTP Transfers",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Shows FTP upload progress");
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String message, TransferRecord record) {
        Intent intent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("FTP Stream")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_upload)
            .setContentIntent(pi)
            .setOngoing(true);

        if (record != null && record.fileSize > 0) {
            builder.setProgress((int) record.fileSize, (int) record.transferred, false);
        }

        return builder.build();
    }

    private void updateNotification(String message, TransferRecord record) {
        NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        manager.notify(NOTIF_ID, buildNotification(message, record));
    }

    @Override
    public void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }
}
