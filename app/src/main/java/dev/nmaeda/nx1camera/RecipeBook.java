package dev.nmaeda.nx1camera;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class RecipeBook {
    private final SharedPreferences prefs;

    RecipeBook(Context context) {
        prefs = context.getSharedPreferences("recipes", Context.MODE_PRIVATE);
    }

    FilmRecipe active() {
        try {
            String text = prefs.getString("active", null);
            if (text != null) return RecipeJson.parse(text);
        } catch (IOException ignored) {
            // 壊れた設定でもカメラの起動は妨げない。
        }
        return FilmRecipe.ORIGINAL;
    }

    void activate(FilmRecipe r) {
        prefs.edit().putString("active", RecipeJson.encode(r)).apply();
    }

    List<FilmRecipe> all() {
        List<FilmRecipe> custom = new ArrayList<>();
        prefs.getAll().forEach((key, value) -> {
            if (!key.startsWith("custom:")) return;
            try {
                custom.add(RecipeJson.parse((String) value));
            } catch (IOException ignored) {
                // 他のレシピは利用可能にする。
            }
        });
        custom.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        List<FilmRecipe> result = new ArrayList<>(FilmRecipe.PRESETS);
        result.addAll(custom);
        return result;
    }

    void add(FilmRecipe r) {
        for (FilmRecipe other : all()) {
            if (other.name.equalsIgnoreCase(r.name)) {
                throw new IllegalArgumentException("That recipe name is already in use.");
            }
        }
        prefs.edit().putString("custom:" + r.name, RecipeJson.encode(r)).apply();
    }

    void remove(FilmRecipe r) {
        prefs.edit().remove("custom:" + r.name).apply();
    }
}
