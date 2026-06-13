package com.ftpstream;

/**
 * TransferRecord - represents one file transfer job.
 * Keeps track of filename, URL, status, and progress.
 */
public class TransferRecord {

    public enum Status {
        QUEUED,       // Waiting to start
        DOWNLOADING,  // Downloading from source URL
        UPLOADING,    // Uploading to FTP server
        DONE,         // Finished successfully
        FAILED        // Something went wrong
    }

    public String id;           // Unique ID
    public String fileName;     // e.g. "movie.mp4"
    public String sourceUrl;    // Where to download from
    public long   fileSize;     // Total bytes (-1 if unknown)
    public long   transferred;  // Bytes transferred so far
    public Status status;
    public String errorMsg;     // Set if status == FAILED
    public long   startTime;    // Unix timestamp when started
    public long   endTime;      // Unix timestamp when done

    public TransferRecord(String id, String fileName, String sourceUrl) {
        this.id         = id;
        this.fileName   = fileName;
        this.sourceUrl  = sourceUrl;
        this.fileSize   = -1;
        this.transferred = 0;
        this.status     = Status.QUEUED;
        this.startTime  = System.currentTimeMillis();
    }

    /** Returns progress as 0-100 integer, or -1 if size unknown */
    public int getProgressPercent() {
        if (fileSize <= 0) return -1;
        return (int) ((transferred * 100L) / fileSize);
    }

    /** Returns a human-readable size string like "4.2 MB / 10 MB" */
    public String getProgressText() {
        if (fileSize <= 0) {
            return formatBytes(transferred) + " transferred";
        }
        return formatBytes(transferred) + " / " + formatBytes(fileSize);
    }

    private String formatBytes(long bytes) {
        if (bytes < 1024)             return bytes + " B";
        if (bytes < 1024 * 1024)      return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }
}
