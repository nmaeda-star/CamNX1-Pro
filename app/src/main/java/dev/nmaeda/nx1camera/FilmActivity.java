package dev.nmaeda.nx1camera;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static dev.nmaeda.nx1camera.CameraUi.AMBER;
import static dev.nmaeda.nx1camera.FilmControls.*;

public final class FilmActivity extends Activity {
    private static final int IMPORT = 21, EXPORT = 22;
    // 640×480 の一時プレビューのみ。Binder に画像を渡さない。
    static CameraFrame reference;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile int generation, revision, stripId;
    private RecipeBook book;
    FilmHistory history;
    private FilmControls ui;
    private TextView sourceTitle, hint, saveCopy;
    private ImageView photo;
    private LinearLayout strip;
    private File[] files = new File[0];
    private File original;
    private FilmSource source;
    private List<FilmRecipe> recipes;
    private Bitmap before, after;
    private FilmRecipe initial;
    private AlertDialog progress;
    private boolean comparing, busy;
    private Runnable pending;
    private String pendingExport;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        book = new RecipeBook(this);
        recipes = book.all();
        initial = book.active();
        FilmRecipe current = initial;
        String requested = getIntent().getStringExtra("source");
        if (state != null) {
            requested = state.getString("source");
            pendingExport = state.getString("export");
            try { current = RecipeJson.parse(state.getString("draft", "")); }
            catch (IOException ignored) { }
        }
        history = new FilmHistory(current);
        buildLayout();
        String target = requested;
        worker.execute(() -> {
            File[] results = FilmSource.originals(getExternalFilesDir(null));
            post(() -> {
                files = results;
                File selected = null;
                for (File f : files) if (f.getName().equals(target)) selected = f;
                if (target == null && reference == null && files.length > 0) selected = files[0];
                if (target != null && selected == null) toast(getString(R.string.missing_original));
                load(selected);
            });
        });
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("source", original == null ? null : original.getName());
        out.putString("export", pendingExport);
        out.putString("draft", RecipeJson.encode(history.current()));
        super.onSaveInstanceState(out);
    }

    @Override protected void onDestroy() {
        generation++;
        revision++;
        stripId++;
        if (isFinishing()) reference = null;
        main.removeCallbacksAndMessages(null);
        if (progress != null) progress.dismiss();
        worker.shutdown();
        super.onDestroy();
    }

    private void post(Runnable run) {
        main.post(() -> { if (!isFinishing() && !isDestroyed()) run.run(); });
    }

    private void buildLayout() {
        ui = new FilmControls(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(INK);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        LinearLayout header = ui.row();
        TextView close = ui.button("×", 24, v -> finish());
        close.setContentDescription(getString(R.string.close));
        header.addView(close, ui.dp(46), MATCH_PARENT);
        sourceTitle = ui.button(getString(R.string.loading), 14, v -> chooseOriginal());
        header.addView(sourceTitle, weight());
        TextView menu = ui.button("⋮", 24, v -> menu());
        menu.setContentDescription(getString(R.string.manage));
        header.addView(menu, ui.dp(46), MATCH_PARENT);
        root.addView(header, MATCH_PARENT, ui.dp(43));

        FrameLayout stage = new FrameLayout(this);
        stage.setBackgroundColor(0xff060708);
        photo = new ImageView(this) {
            @Override public void setPressed(boolean pressed) {
                super.setPressed(pressed);
                compare(pressed);
            }
        };
        photo.setContentDescription(getString(R.string.compare_hint));
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setOnClickListener(v -> {
            if (!v.isInTouchMode()) compare(!comparing);
        });
        stage.addView(photo);
        hint = ui.text("", 10);
        hint.setBackground(ui.round(0xba101112, 7));
        hint.setPadding(ui.dp(7), ui.dp(3), ui.dp(7), ui.dp(3));
        FrameLayout.LayoutParams caption = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        caption.bottomMargin = ui.dp(5);
        stage.addView(hint, caption);
        root.addView(stage, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));

        HorizontalScrollView list = new HorizontalScrollView(this);
        list.setHorizontalScrollBarEnabled(false);
        strip = ui.row();
        list.addView(strip);
        root.addView(list, MATCH_PARENT, ui.dp(74));
        root.addView(ui, MATCH_PARENT, ui.dp(209));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int available = b - t - root.getPaddingTop() - root.getPaddingBottom();
            int height = Math.max(ui.dp(90), Math.min(ui.dp(209), available - ui.dp(320)));
            if (height != ui.getLayoutParams().height) {
                ui.getLayoutParams().height = height;
                ui.requestLayout();
            }
        });
        LinearLayout foot = ui.row();
        foot.setPadding(ui.dp(3), ui.dp(4), ui.dp(6), ui.dp(5));
        foot.addView(ui.button(getString(R.string.save_recipe), 13, v -> nameRecipe(history.current())), weight());
        saveCopy = ui.button(getString(R.string.redevelop), 13, v -> saveCopy());
        saveCopy.setTextColor(AMBER);
        foot.addView(saveCopy, weight());
        TextView apply = ui.button(getString(R.string.apply), 13, v -> {
            book.activate(outputRecipe());
            setResult(RESULT_OK);
            finish();
        });
        apply.setTextColor(INK);
        apply.setBackground(ui.round(AMBER, 10));
        foot.addView(apply, weight());
        root.addView(foot, MATCH_PARENT, ui.dp(54));
        setContentView(root);
        ui.render();
    }

    private void chooseOriginal() {
        List<String> labels = new ArrayList<>();
        if (reference != null) labels.add(getString(R.string.camera_sample));
        for (File f : files) labels.add(label(f));
        if (files.length == 0) {
            toast(getString(R.string.no_original));
            return;
        }
        new AlertDialog.Builder(this).setTitle(getString(R.string.choose_yuv))
                .setItems(labels.toArray(new String[0]), (d, index) -> {
                    int i = reference == null ? index : index - 1;
                    load(i < 0 ? null : files[i]);
                }).setNegativeButton(getString(R.string.close), null).show();
    }

    static String label(File f) {
        String name = f.getName();
        if (!name.matches("IMG_[0-9]{8}_[0-9]{6}_[0-9]{3}_.*")) return name;
        return name.substring(4, 8) + "/" + name.substring(8, 10) + "/" + name.substring(10, 12)
                + "  " + name.substring(13, 15) + ":" + name.substring(15, 17) + ":"
                + name.substring(17, 19) + "." + name.substring(20, 23);
    }

    private void load(File file) {
        int tag = ++generation;
        revision++;
        stripId++;
        original = file;
        saveCopy.setText(file == null ? R.string.redevelop : R.string.save_copy);
        source = null;
        before = after = null;
        photo.setImageBitmap(null);
        strip.removeAllViews();
        sourceTitle.setText(file == null ? getString(R.string.sample_title) : label(file) + "  ▾");
        hint.setText(getString(R.string.loading));
        CameraFrame frame = reference;
        worker.execute(() -> {
            try {
                if (tag != generation) return;
                FilmSource sample = file != null ? FilmSource.read(file, 8) : frame == null ? null :
                        new FilmSource(frame.height, frame.width,
                                Nv21Processor.rotateNv21Clockwise(frame.bytes, frame.width, frame.height));
                post(() -> {
                    if (tag != generation) return;
                    source = sample;
                    thumbnails();
                    changed();
                });
            } catch (Exception error) {
                post(() -> {
                    if (tag == generation) { toast(getString(R.string.open_failed)); thumbnails(); changed(); }
                });
            }
        });
    }

    static Bitmap render(FilmSource sample, FilmRecipe r) throws IOException {
        int w = sample.width, h = sample.height;
        byte[] data = Nv21Processor.developNv21(sample.bytes.clone(), w, h, r);
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        if (!new YuvImage(data, ImageFormat.NV21, w, h, null)
                .compressToJpeg(new Rect(0, 0, w, h), 95, jpeg)) throw new IOException();
        byte[] bytes = jpeg.toByteArray();
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (bitmap == null) throw new IOException("Could not decode the preview.");
        return bitmap;
    }

    private void thumbnails() {
        int tag = ++stripId;
        strip.removeAllViews();
        FilmSource small = source == null ? null : source.thumbnail();
        for (FilmRecipe r : recipes) {
            LinearLayout cell = ui.row();
            cell.setOrientation(LinearLayout.VERTICAL);
            ImageView icon = new ImageView(this);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cell.addView(icon, ui.dp(57), ui.dp(42));
            cell.addView(ui.text(r.name, 10), ui.dp(72), ui.dp(22));
            cell.setOnClickListener(v -> select(r));
            cell.setContentDescription(r.name);
            strip.addView(cell, ui.dp(76), ui.dp(74));
            if (small != null) worker.execute(() -> {
                if (tag != stripId) return;
                try {
                    Bitmap thumb = render(small, r);
                    post(() -> { if (tag == stripId) icon.setImageBitmap(thumb); });
                } catch (IOException | RuntimeException error) {
                    post(() -> {
                        if (tag == stripId) icon.setImageResource(android.R.drawable.ic_menu_report_image);
                    });
                }
            });
        }
    }

    FilmRecipe baseline() {
        for (FilmRecipe r : recipes) if (r.name.equals(history.current().name)) return r;
        return FilmRecipe.ORIGINAL;
    }

    private FilmRecipe outputRecipe() {
        FilmRecipe r = history.current();
        FilmRecipe base = baseline();
        return r.name.equals(base.name) && !r.sameLook(base) ? r.named(getString(R.string.custom)) : r;
    }

    void select(FilmRecipe r) {
        history.set(r);
        changed();
    }

    void changed() {
        ui.render();
        for (int i = 0; i < strip.getChildCount(); i++) {
            View cell = strip.getChildAt(i);
            boolean active = recipes.get(i).name.equals(history.current().name);
            cell.setBackground(ui.round(active ? 0xff443420 : INK, 8));
            cell.setSelected(active);
            if (active) cell.post(() -> cell.requestRectangleOnScreen(
                    new Rect(0, 0, cell.getWidth(), cell.getHeight()), true));
        }
        preview(history.current());
    }

    void preview(FilmRecipe r) {
        int id = ++revision;
        if (pending != null) main.removeCallbacks(pending);
        FilmSource sample = source;
        if (sample == null) {
            hint.setText(R.string.no_preview);
            return;
        }
        Bitmap cached = before;
        pending = () -> worker.execute(() -> {
            if (id != revision) return;
            try {
                Bitmap result = render(sample, r);
                if (id != revision) return;
                Bitmap prior = cached != null ? cached
                        : r.sameLook(initial) ? result : render(sample, initial);
                post(() -> {
                    if (id != revision) return;
                    before = prior;
                    after = result;
                    compare(comparing);
                });
            } catch (IOException | RuntimeException error) {
                post(() -> { if (id == revision) hint.setText(getString(R.string.preview_failed)); });
            }
        });
        main.postDelayed(pending, 50);
    }

    private void compare(boolean hold) {
        comparing = hold;
        if (before == null) return;
        photo.setImageBitmap(hold ? before : after);
        hint.setText(hold ? getString(R.string.before, initial.name) : getString(R.string.compare, outputRecipe().name));
    }

    private void saveCopy() {
        if (busy) return;
        File file = original;
        if (file == null || source == null) {
            chooseOriginal();
            return;
        }
        FilmRecipe recipe = outputRecipe();
        new AlertDialog.Builder(this).setTitle(getString(R.string.save_as))
                .setMessage(getString(R.string.save_details, label(file), recipe.name))
                .setNegativeButton(getString(R.string.cancel), null)
                .setPositiveButton(getString(R.string.save), (d, i) -> {
                    File dir = getExternalFilesDir(null);
                    if (dir == null || OriginalStore.remaining(StorageActivity.available(dir), false, 0) == 0) {
                        toast(dir == null ? "App storage is unavailable." : OriginalStore.LOW);
                        return;
                    }
                    busy = true;
                    progress = new AlertDialog.Builder(this).setMessage(getString(R.string.rendering))
                            .setCancelable(false).show();
                    worker.execute(() -> {
                        try {
                            SaveReport report = CaptureStorage.redevelop(getApplicationContext(), file, recipe);
                            post(() -> done(report.message()));
                        } catch (Exception e) {
                            post(() -> done(getString(R.string.copy_failed, e.getMessage())));
                        }
                    });
                }).show();
    }

    private void done(String message) {
        busy = false;
        progress.dismiss();
        progress = null;
        toast(message);
    }

    private void nameRecipe(FilmRecipe r) {
        EditText name = new EditText(this);
        name.setSingleLine();
        name.setHint(getString(R.string.recipe_name));
        name.setText(r.name);
        name.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.new_recipe))
                .setView(name).setPositiveButton(getString(R.string.save), null)
                .setNegativeButton(getString(R.string.cancel), null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                FilmRecipe named = r.named(name.getText().toString());
                book.add(named);
                recipes = book.all();
                thumbnails();
                select(named);
                dialog.dismiss();
                toast(getString(R.string.saved_recipe));
            } catch (IllegalArgumentException error) {
                name.setError(error.getMessage());
            }
        });
    }

    private void menu() {
        String[] entries = {getString(R.string.import_recipe), getString(R.string.export_recipe), getString(R.string.remove_recipe)};
        new AlertDialog.Builder(this).setTitle(getString(R.string.recipes)).setItems(entries, (dialog, index) -> {
            if (index == 2) { removeRecipe(); return; }
            boolean writing = index == 1;
            Intent picker = new Intent(writing ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType(writing ? "application/json" : "*/*");
            if (writing) {
                pendingExport = RecipeJson.encode(outputRecipe());
                picker.putExtra(Intent.EXTRA_TITLE, "NX1-recipe.json");
            }
            try { startActivityForResult(picker, writing ? EXPORT : IMPORT); }
            catch (android.content.ActivityNotFoundException e) { toast(getString(R.string.no_picker)); }
        }).show();
    }

    private void removeRecipe() {
        List<FilmRecipe> custom = recipes.subList(FilmRecipe.PRESETS.size(), recipes.size());
        if (custom.isEmpty()) { toast(getString(R.string.no_recipes)); return; }
        String[] names = new String[custom.size()];
        for (int i = 0; i < names.length; i++) names[i] = custom.get(i).name;
        new AlertDialog.Builder(this).setTitle(getString(R.string.select_recipe)).setItems(names, (d, i) -> {
            FilmRecipe recipe = custom.get(i);
            new AlertDialog.Builder(this).setTitle(getString(R.string.delete_confirm, recipe.name))
                    .setMessage(getString(R.string.delete_hint))
                    .setNegativeButton(getString(R.string.cancel), null).setPositiveButton(getString(R.string.delete), (dialog, which) -> {
                        book.remove(recipe);
                        recipes = book.all();
                        thumbnails();
                        changed();
                    }).show();
        }).show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        String payload = pendingExport;
        worker.execute(() -> {
            try {
                if (request == IMPORT) {
                    FilmRecipe incoming;
                    try (InputStream in = getContentResolver().openInputStream(uri)) {
                        incoming = RecipeJson.read(in);
                    }
                    post(() -> {
                        select(incoming);
                        toast(getString(R.string.imported));
                    });
                } else if (request == EXPORT && payload != null) {
                    try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        if (out == null) throw new IOException("Could not open the destination.");
                        out.write(payload.getBytes(StandardCharsets.UTF_8));
                    }
                    post(() -> toast(getString(R.string.exported)));
                }
            } catch (Exception error) {
                post(() -> toast(request == IMPORT ? getString(R.string.import_failed)
                        : getString(R.string.export_failed)));
            }
        });
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
