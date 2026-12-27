package com.example.qrscannerapp;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

/** Фоновая отправка очереди (Outbox). WorkManager запускает её, когда есть сеть. */
public class OutboxWorker extends Worker {

    public OutboxWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        return Outbox.sendAll(getApplicationContext()) ? Result.success() : Result.retry();
    }
}
