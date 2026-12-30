package dev.nmaeda.nx1camera;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static android.view.ViewGroup.LayoutParams.*;
import static dev.nmaeda.nx1camera.CameraUi.AMBER;

public final class StorageActivity extends Activity {
    private static final int EXPORT = 41;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final LruCache<String, Bitmap> thumbs = new LruCache<>(32);
    private final Set<String> chosen = new HashSet<>();
    private final Set<String> loading = new HashSet<>();
    private final Rows rows = new Rows();
    private File dir;
    private File[] files = new File[0];
    private TextView summary, count;
    private Button export, delete;
    private AlertDialog progress;

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        dir = getExternalFilesDir(null);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xff101112);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        TextView title = label("‹   Original storage", 19);
        title.setTextColor(AMBER);
        title.setOnClickListener(v -> finish());
        root.addView(title, MATCH_PARENT, dp(52));
        summary = label("", 14);
        root.addView(summary, MATCH_PARENT, WRAP_CONTENT);
        ListView list = new ListView(this);
        list.setAdapter(rows);
        root.addView(list, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        count = label("", 13);
        root.addView(count);
        LinearLayout buttons = new LinearLayout(this);
        export = new Button(this);
        export.setText(R.string.export_zip);
        export.setOnClickListener(v -> chooseDestination());
        delete = new Button(this);
        delete.setText(R.string.delete);
        delete.setTextColor(0xffffab93);
        delete.setOnClickListener(v -> confirmDelete());
        for (Button b : new Button[]{export, delete})
            buttons.addView(b, new LinearLayout.LayoutParams(0, dp(54), 1));
        root.addView(buttons);
        setContentView(root);
        if (state != null && state.getStringArrayList("chosen") != null)
            chosen.addAll(state.getStringArrayList("chosen"));
        refresh();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putStringArrayList("chosen", new ArrayList<>(chosen));
        super.onSaveInstanceState(state);
    }

    private TextView label(String s, int size) {
        TextView label = new TextView(this);
        label.setText(s);
        label.setTextSize(size);
        label.setTextColor(0xfff8f8f6);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setPadding(dp(16), dp(7), dp(16), dp(7));
        return label;
    }

    static long available(File dir) {
        // Do not assume we can reclaim other apps' cache space.
        if (dir == null) return 0;
        try { return new android.os.StatFs(dir.getAbsolutePath()).getAvailableBytes(); }
        catch (IllegalArgumentException | SecurityException e) { return 0; }
    }

    private void refresh() {
        files = FilmSource.originals(dir);
        long free = available(dir);
        String text = StorageText.summary(files.length, free);
        if (dir == null) text = "App storage is unavailable.";
        else if (files.length == 0) text += "\n\nTurn on Save original YUV before taking photos.";
        summary.setText(text);
        rows.notifyDataSetChanged();
        selection();
    }

    private void selection() {
        count.setText(chosen.isEmpty() ? "Select originals to export or delete."
                : String.format(Locale.US, "%d selected  •  %.1f MB", chosen.size(),
                        chosen.size() * (long) FilmSource.SIZE / 1e6));
        export.setEnabled(!chosen.isEmpty());
        delete.setEnabled(!chosen.isEmpty());
    }

    private final class Rows extends BaseAdapter {
        public int getCount() { return files.length; }
        public File getItem(int index) { return files[index]; }
        public long getItemId(int index) { return index; }
        public View getView(int position, View recycled, ViewGroup parent) {
            File file = getItem(position);
            String name = file.getName();
            LinearLayout row = (LinearLayout) recycled;
            if (row == null) {
                row = new LinearLayout(StorageActivity.this);
                row.setPadding(dp(14), dp(6), dp(12), dp(6));
                row.addView(new ImageView(StorageActivity.this), dp(54), dp(72));
                CheckBox box = new CheckBox(StorageActivity.this);
                box.setTextSize(14);
                row.addView(box, MATCH_PARENT, dp(72));
            }
            CheckBox box = (CheckBox) row.getChildAt(1);
            box.setOnCheckedChangeListener(null);
            box.setText(FilmActivity.label(file));
            box.setChecked(chosen.contains(name));
            box.setOnCheckedChangeListener((button, on) -> {
                if (on) chosen.add(name); else chosen.remove(name);
                selection();
            });
            row.setOnClickListener(v -> box.toggle());
            ImageView image = (ImageView) row.getChildAt(0);
            image.setTag(name);
            image.setImageBitmap(thumbs.get(name));
            if (thumbs.get(name) == null && loading.add(name)) worker.execute(() -> {
                Bitmap bitmap;
                try { bitmap = FilmActivity.render(FilmSource.read(file, 8).thumbnail(), FilmRecipe.ORIGINAL); }
                catch (Exception e) { bitmap = null; }
                Bitmap result = bitmap;
                runOnUiThread(() -> {
                    loading.remove(name);
                    if (result != null && !isDestroyed()) {
                        thumbs.put(name, result);
                        if (name.equals(image.getTag())) image.setImageBitmap(result);
                        else notifyDataSetChanged();
                    }
                });
            });
            return row;
        }
    }

    private void confirmDelete() {
        ArrayList<String> names = new ArrayList<>(chosen);
        new AlertDialog.Builder(this).setTitle(StorageText.confirm(names.size()))
                .setMessage(StorageText.warning(names.size()))
                .setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, i) -> {
                    busy("Deleting selection…");
                    worker.execute(() -> {
                        int n = OriginalStore.delete(dir, names);
                        done(StorageText.deleted(n, names.size()), true);
                    });
                }).show();
    }

    private void chooseDestination() {
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_TITLE, "CamNX1-originals.zip"), EXPORT);
        } catch (RuntimeException e) { message("No file picker available."); }
    }

    @Override protected void onActivityResult(int request, int result, Intent intent) {
        super.onActivityResult(request, result, intent);
        if (request != EXPORT || result != RESULT_OK || intent == null) return;
        Uri uri = intent.getData();
        if (uri == null || !"content".equals(uri.getScheme()) || chosen.isEmpty()) {
            message("Select files and a destination again.");
            return;
        }
        ArrayList<String> names = new ArrayList<>(chosen);
        busy("Exporting selection and metadata…");
        worker.execute(() -> {
            try {
                OutputStream out = getContentResolver().openOutputStream(uri, "wt");
                if (out == null) throw new IOException();
                OriginalStore.export(dir, names, out);
                done(StorageText.exported(names.size()), false);
            } catch (Exception e) {
                done("Export failed. Discard any partial ZIP. Originals are unchanged.", false);
            }
        });
    }

    private void busy(String text) {
        progress = new AlertDialog.Builder(this).setMessage(text).setCancelable(false).show();
    }

    private void done(String text, boolean reset) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            progress.dismiss();
            if (reset) chosen.clear();
            refresh();
            message(text);
        });
    }

    private void message(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }

    @Override protected void onDestroy() {
        if (progress != null) progress.dismiss();
        worker.shutdown();
        super.onDestroy();
    }
}
