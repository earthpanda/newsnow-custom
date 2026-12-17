package com.earthpanda.newsnow.data;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class SourceAuditInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        File directory = getTargetContext().getFilesDir();
        try (BufferedReader input = new BufferedReader(new FileReader(new File(directory, "audit-input.json")));
             BufferedWriter output = new BufferedWriter(new FileWriter(new File(directory, "audit-output.jsonl")))) {
            StringBuilder value = new StringBuilder();
            for (String line; (line = input.readLine()) != null;) value.append(line);
            JSONArray catalog = new JSONArray(value.toString());
            ExecutorService pool = Executors.newFixedThreadPool(9);
            for (int i = 0; i < catalog.length(); i++) {
                JSONObject feed = catalog.getJSONObject(i);
                pool.submit(() -> record(feed, output));
            }
            pool.shutdown();
            if (!pool.awaitTermination(8, TimeUnit.MINUTES)) {
                pool.shutdownNow();
                throw new IllegalStateException("超时");
            }
            result.putInt("sources", catalog.length());
            finish(Activity.RESULT_OK, result);
        } catch (Exception failure) {
            result.putString("error", failure.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private static void record(JSONObject feed, BufferedWriter output) {
        JSONObject result = new JSONObject();
        try {
            PublicSources.ListResult list = PublicSources.read(feed);
            result.put("id", feed.optString("id")).put("name", feed.optString("name"))
                  .put("count", list.rows().size()).put("listProblem", list.problem()).put("endpoint", list.endpoint());
            JSONArray samples = new JSONArray();
            int count = 0;
            int maximum = feed.optString("kind").equals("daily") ? 2 : 3;
            for (PublicSources.Row row : list.rows().subList(0, Math.min(maximum, list.rows().size()))) {
                PublicSources.Detail detail = PublicSources.detail(row);
                boolean body = detail.kind().equals("正文");
                if (body) count++;
                samples.put(new JSONObject().put("title", row.title()).put("url", row.url())
                        .put("kind", detail.kind()).put("reason", detail.reason()).put("page", detail.page())
                        .put("bodyCharacters", detail.text().length())
                        .put("preview", detail.text().substring(0, Math.min(150, detail.text().length())))
                        .put("hasImage", !detail.image().trim().isEmpty()));
            }
            result.put("body", count).put("samples", samples);
            synchronized (output) {
                output.write(result.toString());
                output.newLine();
                output.flush();
            }
        } catch (Throwable failure) {
            Log.e("NewsSourceAudit", feed.optString("id"), failure);
            try {
                result.put("id", feed.optString("id")).put("error", failure.toString());
                synchronized (output) {
                    output.write(result.toString());
                    output.newLine();
                    output.flush();
                }
            } catch (Exception writeFailure) {
                Log.e("NewsSourceAudit", "Unable to record failure", writeFailure);
            }
        }
    }
}
