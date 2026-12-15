package com.wenotes.app;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.time.Instant;
import java.time.ZoneId;

public final class SyncWorker extends Worker {
    private static final String NOW = "sync_now";
    private static final String PERIODIC = "sync_periodic";
    private static final String MANUAL = "manual_sync";
    private static SyncWorker running;
    private long activeGeneration;

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    static void schedule(Context context) {
        Constraints network = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build();
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(SyncWorker.class, 6, TimeUnit.HOURS)
                .setInitialDelay(6, TimeUnit.HOURS).setConstraints(network).build();
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    static void syncNow(Context context) {
        syncNow(context, true);
    }

    static synchronized void syncNow(Context context, boolean manual) {
        HighlightStore store = new HighlightStore(context);
        if (active(store.generation())) return;
        if (manual) store.setStatus(context.getString(R.string.waiting_sync));
        Constraints network = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build();
        OneTimeWorkRequest.Builder request = new OneTimeWorkRequest.Builder(SyncWorker.class)
                .setConstraints(network);
        if (manual) request.addTag(MANUAL);
        WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, request.build());
    }

    private static boolean active(long generation) {
        return running != null && !running.isStopped() && running.activeGeneration == generation;
    }

    static void cancel(Context context) {
        WorkManager.getInstance(context).cancelUniqueWork(NOW);
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        HighlightStore store = new HighlightStore(context);
        long generation = store.generation();
        synchronized (SyncWorker.class) {
            if (isStopped()) return Result.failure();
            if (active(generation)) return Result.success();
            running = this;
            activeGeneration = generation;
        }
        try {
            String key = new SecretStore(context).read();
            if (key.isEmpty()) {
                store.setStatus("请先在应用内设置 API Key", generation);
                return Result.failure();
            }
            store.beginAttempt(generation, getTags().contains(MANUAL));
            ApiUpdateManager updates = new ApiUpdateManager(context);
            updates.check(false);
            if (isStopped() || generation != store.generation()) return Result.failure();
            BooleanSupplier stopped = () -> isStopped() || generation != store.generation();
            WeReadApi api = new WeReadApi(key, updates, stopped);
            LibrarySnapshot previous = store.readLibrary();
            SyncJournal journal = new SyncJournal(context.getFilesDir(), generation, store::generation);
            LibrarySnapshot snapshot = new LibrarySync(api, stopped,
                    message -> store.setStatus(message, generation))
                    .fetch(previous, store.lastSync(), System.currentTimeMillis(), journal);
            ReadingStatistics statistics = previous.readingStatistics;
            String statisticsStatus = "";
            store.setStatus("正在同步本周和上周的阅读统计…", generation);
            try {
                statistics = ReadingStatistics.fetch(api, Instant.now().getEpochSecond(), ZoneId.systemDefault(), stopped);
            } catch (CancellationException | InterruptedException error) {
                throw error;
            } catch (Exception error) {
                // Statistics are optional: preserve both existing durations and successfully fetched notes.
                statisticsStatus = " · 阅读统计暂未更新（" + (error instanceof IllegalStateException
                        ? error.getMessage() : "/readdata/detail 响应异常") + "）";
            }
            snapshot = snapshot.withReadingStatistics(statistics);
            if (isStopped() || !key.equals(new SecretStore(context).read())
                    || !store.replace(snapshot, generation)) return Result.failure();
            journal.clear();
            long shelfCount = snapshot.books.stream().filter(book -> book.onShelf).count();
            store.setStatus("同步完成 · " + shelfCount + " 个书架条目 · "
                    + snapshot.notes.size() + " 条笔记内容"
                    + statisticsStatus, generation);
            HighlightWidgetProvider.renderAll(context);
            return Result.success();
        } catch (Exception error) {
            if (isStopped() || generation != store.generation()) return Result.failure();
            String message = error.getMessage();
            store.setStatus("同步失败：" + (message == null || message.isEmpty()
                    ? error.getClass().getSimpleName() : message), generation);
            HighlightWidgetProvider.renderAll(context);
            return Result.failure();
        } finally {
            synchronized (SyncWorker.class) {
                if (running == this) running = null;
            }
        }
    }
}
