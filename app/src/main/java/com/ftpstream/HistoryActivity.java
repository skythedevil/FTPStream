package com.ftpstream;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * HistoryActivity - shows all transfers (current session).
 * Lists filename, status, size transferred, and time.
 */
public class HistoryActivity extends AppCompatActivity {

    private RecyclerView recyclerView;
    private TextView tvEmpty;
    private TransferAdapter adapter;
    private FtpUploadService uploadService;
    private boolean serviceBound = false;

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            uploadService = ((FtpUploadService.LocalBinder) service).getService();
            serviceBound = true;
            refreshList();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            serviceBound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_history);

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Transfer History");
        }

        recyclerView = findViewById(R.id.recycler_view);
        tvEmpty      = findViewById(R.id.tv_empty);

        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        Intent serviceIntent = new Intent(this, FtpUploadService.class);
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);
    }

    private void refreshList() {
        if (!serviceBound) return;
        List<TransferRecord> transfers = uploadService.getTransfers();

        if (transfers.isEmpty()) {
            tvEmpty.setVisibility(View.VISIBLE);
            recyclerView.setVisibility(View.GONE);
        } else {
            tvEmpty.setVisibility(View.GONE);
            recyclerView.setVisibility(View.VISIBLE);
            adapter = new TransferAdapter(transfers);
            recyclerView.setAdapter(adapter);
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    @Override
    protected void onDestroy() {
        if (serviceBound) {
            unbindService(serviceConnection);
        }
        super.onDestroy();
    }

    // --- RecyclerView Adapter ---

    static class TransferAdapter extends RecyclerView.Adapter<TransferAdapter.ViewHolder> {

        private final List<TransferRecord> transfers;
        private final SimpleDateFormat sdf = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

        TransferAdapter(List<TransferRecord> transfers) {
            this.transfers = transfers;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_transfer, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            TransferRecord r = transfers.get(position);
            holder.tvFileName.setText(r.fileName);
            holder.tvProgress.setText(r.getProgressText());
            holder.tvTime.setText(sdf.format(new Date(r.startTime)));

            switch (r.status) {
                case DONE:
                    holder.tvStatus.setText("✓ Done");
                    holder.tvStatus.setTextColor(0xFF2E7D32); // dark green
                    holder.progressBar.setVisibility(View.GONE);
                    break;
                case FAILED:
                    holder.tvStatus.setText("✗ Failed");
                    holder.tvStatus.setTextColor(0xFFC62828); // dark red
                    holder.progressBar.setVisibility(View.GONE);
                    holder.tvProgress.setText(r.errorMsg);
                    break;
                case UPLOADING:
                    holder.tvStatus.setText("⬆ Uploading");
                    holder.tvStatus.setTextColor(0xFF1565C0); // dark blue
                    holder.progressBar.setVisibility(View.VISIBLE);
                    int pct = r.getProgressPercent();
                    holder.progressBar.setIndeterminate(pct < 0);
                    if (pct >= 0) holder.progressBar.setProgress(pct);
                    break;
                case DOWNLOADING:
                    holder.tvStatus.setText("⬇ Downloading");
                    holder.tvStatus.setTextColor(0xFF6A1B9A); // dark purple
                    holder.progressBar.setVisibility(View.VISIBLE);
                    holder.progressBar.setIndeterminate(true);
                    break;
                default:
                    holder.tvStatus.setText("Queued");
                    holder.tvStatus.setTextColor(0xFF555555);
                    holder.progressBar.setVisibility(View.VISIBLE);
                    holder.progressBar.setIndeterminate(true);
            }
        }

        @Override
        public int getItemCount() {
            return transfers.size();
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvFileName, tvStatus, tvProgress, tvTime;
            ProgressBar progressBar;

            ViewHolder(View v) {
                super(v);
                tvFileName   = v.findViewById(R.id.tv_file_name);
                tvStatus     = v.findViewById(R.id.tv_status);
                tvProgress   = v.findViewById(R.id.tv_progress);
                tvTime       = v.findViewById(R.id.tv_time);
                progressBar  = v.findViewById(R.id.progress_bar);
            }
        }
    }
}
