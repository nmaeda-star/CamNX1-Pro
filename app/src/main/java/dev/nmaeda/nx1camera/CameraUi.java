package dev.nmaeda.nx1camera;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.function.IntConsumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static dev.nmaeda.nx1camera.DialScale.*;

final class CameraUi extends FrameLayout {
    interface Actions {
        void shoot();
        void update();
        void focus(float x, float y);
        void logs();
        void preview();
        default void storage() {}
        default void help() {}
        default void films() {}
    }

    static final int AMBER = 0xffffb243;
    private static final int WHITE = 0xfff8f8f6, GREY = 0xffadafb1, BLACK = 0xff101112;
    private static final int[] WB_MODES = {CaptureRequest.CONTROL_AWB_MODE_AUTO,
            CaptureRequest.CONTROL_AWB_MODE_DAYLIGHT, CaptureRequest.CONTROL_AWB_MODE_CLOUDY_DAYLIGHT,
            CaptureRequest.CONTROL_AWB_MODE_FLUORESCENT, CaptureRequest.CONTROL_AWB_MODE_INCANDESCENT};

    final TextureView texture;
    private final Actions actions;
    private final FrameLayout finder;
    private final Overlay overlay;
    private final TextView status, format, mode, lock, settings, film;
    private FilmRecipe recipe;
    private final LinearLayout params;
    private final TextView[] values = new TextView[4];
    private final ExposureDial dial;
    private final FrameLayout shutter;
    private final View center;
    private final ProgressBar busy;
    private final ImageView thumb;
    private final int[] steps = {SS.initial(), ISO.initial(), EV.initial(), WB.initial()};
    private DialScale selected = EV;
    private boolean manual, locked, yuv, selecting;
    private int style = 1;
    private float focusDistance, lastFocus;
    private String actualSs = "—", actualIso = "—";
    private final Runnable hide = this::hideStatus;

    CameraUi(Context context, Actions actions) {
        super(context);
        this.actions = actions;
        setBackgroundColor(BLACK);
        setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                setPadding(safe.left, safe.top, safe.right, safe.bottom);
            } else {
                setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        finder = new FrameLayout(context);
        addView(finder);
        texture = new TextureView(context);
        finder.addView(texture);
        overlay = new Overlay(context);
        finder.addView(overlay);
        format = text("JPEG", 13);
        format.setMaxLines(1);
        format.setBackground(bg(0xb0101112, 20));
        format.setOnClickListener(v -> options());
        finder.addView(format);
        recipe = new RecipeBook(context).active();
        film = text("", 13);
        film.setMaxLines(1);
        film.setEllipsize(android.text.TextUtils.TruncateAt.END);
        film.setPadding(dp(6), 0, dp(6), 0);
        film.setBackground(bg(0xcc101112, 20));
        film.setOnClickListener(v -> actions.films());
        finder.addView(film);
        settings = text("⚙", 23);
        settings.setContentDescription(getContext().getString(R.string.settings));
        settings.setBackground(bg(0xb0101112, 32));
        settings.setOnClickListener(v -> options());
        finder.addView(settings);

        status = text("", 13);
        status.setBackground(bg(0xdc101112, 12));
        status.setPadding(dp(10), dp(6), dp(10), dp(6));
        status.setVisibility(GONE);
        LayoutParams toast = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        toast.bottomMargin = dp(65);
        finder.addView(status, toast);

        params = new LinearLayout(context);
        params.setGravity(Gravity.CENTER);
        addView(params);
        mode = text("AE", 16);
        mode.setBackground(bg(0xff2a2b2d, 8));
        mode.setOnClickListener(v -> {
            manual = !manual;
            choose(manual ? SS : EV);
            actions.update();
        });
        LinearLayout.LayoutParams modeSize = weight();
        modeSize.setMargins(dp(5), dp(8), dp(5), dp(8));
        params.addView(mode, modeSize);
        for (DialScale item : DialScale.values()) {
            TextView field = text("", 15);
            values[item.ordinal()] = field;
            field.setOnClickListener(v -> {
                if (item == EV && manual || (item == SS || item == ISO) && !manual) {
                    message(manual ? getContext().getString(R.string.ae_hint) : getContext().getString(R.string.manual_hint));
                    return;
                }
                choose(item);
            });
            params.addView(field, weight());
        }
        dial = new ExposureDial(context);
        dial.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) {
                if (selecting) return;
                steps[selected.ordinal()] = progress;
                render();
                actions.update();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        addView(dial);

        shutter = new FrameLayout(context);
        shutter.setContentDescription(getContext().getString(R.string.shutter));
        GradientDrawable ring = bg(Color.TRANSPARENT, 200);
        ring.setStroke(dp(3), WHITE);
        shutter.setBackground(ring);
        center = new View(context);
        center.setBackground(bg(WHITE, 200));
        LayoutParams inner = new LayoutParams(MATCH_PARENT, MATCH_PARENT);
        int gap = dp(6);
        inner.setMargins(gap, gap, gap, gap);
        shutter.addView(center, inner);
        busy = new ProgressBar(context);
        busy.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(AMBER));
        busy.setVisibility(GONE);
        shutter.addView(busy);
        shutter.setOnClickListener(v -> actions.shoot());
        addView(shutter);

        thumb = new ImageView(context);
        thumb.setContentDescription(getContext().getString(R.string.last_photo));
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(bg(0xff292b2c, 8));
        thumb.setClipToOutline(true);
        thumb.setImageResource(android.R.drawable.ic_menu_gallery);
        thumb.setOnClickListener(v -> actions.preview());
        addView(thumb);
        lock = text("AF", 15);
        lock.setBackground(bg(0xff252628, 32));
        lock.setOnClickListener(v -> {
            locked = !locked;
            if (locked) focusDistance = lastFocus;
            render();
            actions.update();
        });
        addView(lock);
        choose(EV);
    }

    private int dp(int size) { return Math.round(size * getResources().getDisplayMetrics().density); }

    private GradientDrawable bg(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private TextView text(String value, int sp) {
        TextView v = new TextView(getContext());
        v.setTextColor(WHITE);
        v.setGravity(Gravity.CENTER);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        v.setTextSize(sp);
        v.setIncludeFontPadding(false);
        v.setText(value);
        return v;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
    }

    private static void place(View v, int x, int y, int w, int h) {
        LayoutParams lp = (LayoutParams) v.getLayoutParams();
        lp.width = w;
        lp.height = h;
        lp.leftMargin = x;
        lp.topMargin = y;
        lp.gravity = Gravity.TOP | Gravity.START;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int h = MeasureSpec.getSize(heightSpec) - getPaddingTop() - getPaddingBottom();
        if (w > 0 && h > 0) {
            // 実機の上下インセットを引いても 540×720 と下部操作領域を確保する。
            int controls = Math.min(h / 2, w * 11 / 20);
            int fw = Math.max(1, Math.min(w, (h - controls) * 3 / 4));
            int fh = fw * 4 / 3;
            place(finder, (w-fw)/2, 0, fw, fh);
            int pad = fw / 28;
            place(format, pad, pad, fw * (yuv ? 36 : 20) / 100, fw/10);
            int filmWidth = fw * 40 / 100;
            place(film, yuv ? fw * 42 / 100 : (fw - filmWidth) / 2, pad, filmWidth, fw/10);
            film.setTextSize(TypedValue.COMPLEX_UNIT_PX, fw * .039f);
            place(settings, fw - pad - fw/9, pad, fw/9, fw/9);
            format.setTextSize(TypedValue.COMPLEX_UNIT_PX, fw * .039f);
            settings.setTextSize(TypedValue.COMPLEX_UNIT_PX, fw * .074f);
            int panel = h - fh;
            int row = panel * 30 / 100;
            place(params, 0, fh, w, row);
            place(dial, 0, fh + row, w, panel / 4);
            int y = fh + panel * 77 / 100;
            int diameter = Math.min(w / 4, panel * 39 / 100);
            int side = Math.min(w/6, diameter);
            place(shutter, (w - diameter)/2, y - diameter/2, diameter, diameter);
            place(thumb, w/6-side/2, y-side/2, side, side);
            place(lock, w*5/6-side/2, y-side/2, side, side);
            mode.setTextSize(TypedValue.COMPLEX_UNIT_PX, w*.05f);
            lock.setTextSize(TypedValue.COMPLEX_UNIT_PX, w*.046f);
            for (TextView v : values) v.setTextSize(TypedValue.COMPLEX_UNIT_PX, w*.044f);
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    void useRecipe() {
        recipe = new RecipeBook(getContext()).active();
        style = 1;
        render();
        message(getContext().getString(R.string.applied, recipe.name));
    }

    private void showRecipe() {
        String label = style == 1 ? recipe.name : style == 0 ? getContext().getString(R.string.standard) : getContext().getString(R.string.flat);
        film.setText(getContext().getString(R.string.recipe_button, label));
        film.setTextColor(style == 1 ? AMBER : WHITE);
        film.setContentDescription(getContext().getString(R.string.edit_recipe, label));
    }

    CaptureContext.Settings snapshot() {
        return new CaptureContext.Settings(manual, exposure(steps[0]), sensitivity(steps[1]),
                steps[2] - 4, WB_MODES[steps[3]], locked, focusDistance,
                style != 0, style == 1, yuv, recipe);
    }

    private void choose(DialScale item) {
        selected = item;
        selecting = true;
        dial.select(item, steps[item.ordinal()]);
        selecting = false;
        render();
    }

    private void render() {
        showRecipe();
        mode.setText(manual ? "M" : "AE");
        lock.setText(locked ? "AF-L" : "AF");
        lock.setTextColor(locked ? AMBER : WHITE);
        lock.setContentDescription(locked ? getContext().getString(R.string.unlock) : getContext().getString(R.string.lock));
        String output = yuv ? "JPEG + YUV" : "JPEG";
        if (!output.contentEquals(format.getText())) {
            format.setText(output);
            format.requestLayout();
        }
        for (DialScale item : DialScale.values()) {
            TextView field = values[item.ordinal()];
            String value = item.label(steps[item.ordinal()]);
            if (!manual && item == SS) value = actualSs;
            if (!manual && item == ISO) value = actualIso;
            if (manual && item == EV) value = "—";
            setReading(item, value);
            field.setTextColor(selected == item ? AMBER : manual && item == EV ? GREY : WHITE);
            field.setSelected(selected == item);
            if (selected == item) dial.setContentDescription(item.name() + " " + value);
        }
    }

    private void setReading(DialScale item, String text) {
        TextView field = values[item.ordinal()];
        String label = item.name() + "\n" + text;
        if (!label.contentEquals(field.getText())) {
            android.text.SpannableString title = new android.text.SpannableString(label);
            title.setSpan(new android.text.style.RelativeSizeSpan(.8f), 0, item.name().length(), 0);
            field.setText(title);
        }
    }

    void reading(Long exposure, Integer iso, Float distance, Integer af) {
        if (distance != null) lastFocus = distance;
        if (exposure != null) actualSs = formatSpeed(exposure);
        if (iso != null) actualIso = Integer.toString(iso);
        if (!manual) {
            setReading(SS, actualSs);
            setReading(ISO, actualIso);
        }
        overlay.af(af);
    }

    void clearFocusMarker() {
        overlay.removeCallbacks(overlay.clear);
        overlay.clear.run();
    }

    void shooting(boolean active) {
        shutter.setEnabled(!active);
        busy.setVisibility(active ? VISIBLE : GONE);
        center.setAlpha(active ? .4f : 1f);
        if (active) center.animate().scaleX(.88f).scaleY(.88f).setDuration(80).start();
        else center.animate().scaleX(1).scaleY(1).setDuration(100).start();
    }

    void thumbnail(Bitmap image) { thumb.setImageBitmap(image); }
    void histogram(int[] bins) { overlay.bins = bins; overlay.invalidate(); }
    void hideStatus() { status.setVisibility(GONE); }
    void message(String text) {
        status.removeCallbacks(hide);
        status.setText(text);
        status.setVisibility(VISIBLE);
        status.postDelayed(hide, 2200);
    }

    private void options() {
        Dialog dialog = new Dialog(getContext(), android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout sheet = new LinearLayout(getContext());
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(dp(18), dp(10), dp(18), dp(22));
        sheet.setBackground(bg(0xff171819, 20));
        LinearLayout top = new LinearLayout(getContext());
        TextView title = text(getContext().getString(R.string.settings), 19);
        title.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(title, weight());
        TextView close = text("×", 24);
        close.setContentDescription(getContext().getString(R.string.close));
        close.setOnClickListener(v -> dialog.dismiss());
        top.addView(close, dp(48), dp(48));
        sheet.addView(top, MATCH_PARENT, dp(52));
        TextView heading = text(getContext().getString(R.string.processing), 14);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setTextColor(GREY);
        sheet.addView(heading, MATCH_PARENT, dp(36));
        LinearLayout items = new LinearLayout(getContext());
        items.setBackground(bg(0xff292b2c, 9));
        sheet.addView(items, MATCH_PARENT, dp(50));
        TextView hint = text("", 12);
        hint.setTextColor(GREY);
        hint.setGravity(Gravity.CENTER_VERTICAL);
        hint.setMinHeight(dp(52));
        sheet.addView(hint, MATCH_PARENT, WRAP_CONTENT);
        String[] styles = {getContext().getString(R.string.standard), getContext().getString(R.string.nx1), getContext().getString(R.string.flat)};
        String[] hints = {getContext().getString(R.string.standard_hint), getContext().getString(R.string.nx1_hint),
                getContext().getString(R.string.flat_hint)};
        IntConsumer selectStyle = index -> {
            style = index;
            showRecipe();
            for (int i = 0; i < items.getChildCount(); i++) {
                TextView button = (TextView) items.getChildAt(i);
                button.setSelected(i == style);
                button.setTextColor(i == style ? BLACK : WHITE);
                button.setBackground(bg(i == style ? AMBER : Color.TRANSPARENT, 9));
            }
            hint.setText(hints[index]);
        };
        for (int i = 0; i < styles.length; i++) {
            final int index = i;
            TextView button = text(styles[i], 13);
            button.setOnClickListener(v -> selectStyle.accept(index));
            items.addView(button, weight());
        }
        selectStyle.accept(style);
        TextView edit = text(getContext().getString(R.string.recipes_link), 15);
        edit.setGravity(Gravity.CENTER_VERTICAL);
        edit.setTextColor(AMBER);
        edit.setOnClickListener(v -> { dialog.dismiss(); actions.films(); });
        sheet.addView(edit, MATCH_PARENT, dp(48));
        toggle(sheet, getContext().getString(R.string.keep_yuv), yuv, enabled -> {
            yuv = enabled;
            render();
            requestLayout();
        });
        toggle(sheet, getContext().getString(R.string.histogram), overlay.histogram, enabled -> overlay.histogram = enabled);
        toggle(sheet, getContext().getString(R.string.grid), overlay.grid, enabled -> overlay.grid = enabled);
        TextView storage = text("Original storage  ›", 15);
        storage.setGravity(Gravity.CENTER_VERTICAL);
        storage.setOnClickListener(v -> { dialog.dismiss(); actions.storage(); });
        sheet.addView(storage, MATCH_PARENT, dp(48));
        TextView help = text("Help and about  ›", 15);
        help.setGravity(Gravity.CENTER_VERTICAL);
        help.setOnClickListener(v -> { dialog.dismiss(); actions.help(); });
        sheet.addView(help, MATCH_PARENT, dp(48));
        TextView logs = text(getContext().getString(R.string.share_log), 14);
        logs.setGravity(Gravity.CENTER_VERTICAL);
        logs.setTextColor(GREY);
        logs.setOnClickListener(v -> { dialog.dismiss(); actions.logs(); });
        sheet.addView(logs, MATCH_PARENT, dp(52));
        ScrollView scroll = new ScrollView(getContext());
        scroll.addView(sheet);
        dialog.setContentView(scroll);
        Window window = dialog.getWindow();
        window.setBackgroundDrawableResource(android.R.color.transparent);
        window.setGravity(Gravity.BOTTOM);
        window.setLayout(MATCH_PARENT, WRAP_CONTENT);
        dialog.show();
    }

    private void toggle(LinearLayout sheet, String title, boolean initial,
                        java.util.function.Consumer<Boolean> action) {
        Switch control = new Switch(getContext());
        control.setText(title);
        control.setTextSize(14);
        control.setTextColor(WHITE);
        control.setChecked(initial);
        control.setMinHeight(dp(60));
        control.setThumbTintList(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{AMBER, WHITE}));
        control.setTrackTintList(new android.content.res.ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{0x99ffb243, 0xff505254}));
        control.setOnCheckedChangeListener((v, enabled) -> {
            action.accept(enabled);
            overlay.invalidate();
        });
        sheet.addView(control, MATCH_PARENT, WRAP_CONTENT);
    }

    private final class Overlay extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int[] bins;
        private boolean grid, histogram = true, large;
        private float x, y;
        private int focusColor;
        private final Runnable clear = () -> { focusColor = 0; invalidate(); };

        Overlay(Context context) {
            super(context);
            setContentDescription(getContext().getString(R.string.tap_focus));
            setClickable(true);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                x = event.getX();
                y = event.getY();
                performClick();
            }
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            if (histogram && x < getWidth() * (large ? .65f : .34f)
                    && y > getHeight() - getWidth() * (large ? .34f : .19f)) {
                large = !large;
            } else {
                locked = false;
                render();
                focusColor = AMBER;
                removeCallbacks(clear);
                postDelayed(clear, 4000);
                actions.focus(x, y);
            }
            invalidate();
            return true;
        }

        void af(Integer state) {
            if (focusColor != AMBER || state == null) return;
            if (state == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED) focusColor = 0xff91f7b9;
            else if (state == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED) focusColor = 0xffff6060;
            else return;
            removeCallbacks(clear);
            postDelayed(clear, 1500);
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            paint.setStyle(Paint.Style.FILL);
            if (grid) {
                paint.setColor(0x80ffffff);
                paint.setStrokeWidth(1);
                for (int i = 1; i <= 2; i++) {
                    c.drawLine(w*i/3, 0, w*i/3, h, paint);
                    c.drawLine(0, h*i/3, w, h*i/3, paint);
                }
            }
            if (histogram && bins != null) {
                int max = 1;
                for (int bin : bins) max = Math.max(max, bin);
                float size = w * (large ? .6f : .29f), bottom = h - w*.04f;
                paint.setColor(0xaa101112);
                c.drawRoundRect(w*.04f, bottom - size/2, w*.04f + size, bottom, 9, 9, paint);
                paint.setColor(WHITE);
                float step = size*.86f/bins.length;
                for (int i = 0; i < bins.length; i++) {
                    float left = w*.04f + size*.07f + step*i;
                    float base = bottom - size*.06f;
                    c.drawRect(left, base - size*.38f*bins[i]/max, left+step, base, paint);
                }
            }
            if (focusColor != 0) {
                paint.setColor(focusColor);
                paint.setStrokeWidth(w*.006f);
                for (int dx = -1; dx <= 1; dx += 2) {
                    for (int dy = -1; dy <= 1; dy += 2) {
                        float left = x + dx*w*.09f, top = y + dy*w*.09f;
                        c.drawLine(left, top, left - dx*w*.04f, top, paint);
                        c.drawLine(left, top, left, top - dy*w*.04f, paint);
                    }
                }
            }
        }
    }
}
