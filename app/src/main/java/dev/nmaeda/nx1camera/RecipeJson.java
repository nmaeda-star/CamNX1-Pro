package dev.nmaeda.nx1camera;

import android.util.JsonReader;
import android.util.JsonToken;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** 公開用のファイルには撮影情報を入れない。未知のエンジンや欠落した項目を黙って補わない。 */
final class RecipeJson {
    private static final String BASE = "nx1_original_v1";

    static JSONObject object(FilmRecipe recipe) throws JSONException {
        JSONObject values = new JSONObject();
        for (FilmRecipe.Param p : FilmRecipe.Param.values()) {
            if (p == FilmRecipe.Param.BRIGHTNESS) values.put(p.key(), recipe.get(p) / 10.0);
            else values.put(p.key(), recipe.get(p));
        }
        return new JSONObject().put("schemaVersion", 1).put("engineVersion", 1)
                .put("name", recipe.name).put("base", BASE).put("adjustments", values);
    }

    static String encode(FilmRecipe recipe) {
        try {
            return object(recipe).toString(2);
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static FilmRecipe read(InputStream in) throws IOException {
        if (in == null) throw new IOException("Could not open the file.");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        int count;
        while ((count = in.read(buffer)) != -1) {
            if (out.size() + count > 16384) throw new IOException("File exceeds 16 KiB.");
            out.write(buffer, 0, count);
        }
        return parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString());
    }

    static FilmRecipe parse(String text) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.setLenient(false);
            Set<String> keys = new HashSet<>();
            String name = null;
            int[] values = new int[FilmRecipe.Param.values().length];
            reader.beginObject();
            while (reader.hasNext()) {
                String key = reader.nextName();
                require(keys.add(key));
                switch (key) {
                    case "schemaVersion":
                    case "engineVersion":
                        require(number(reader, 0) == 1);
                        break;
                    case "base":
                        require(reader.peek() == JsonToken.STRING && BASE.equals(reader.nextString()));
                        break;
                    case "name":
                        require(reader.peek() == JsonToken.STRING);
                        name = reader.nextString();
                        break;
                    case "adjustments":
                        Set<String> fields = new HashSet<>();
                        reader.beginObject();
                        while (reader.hasNext()) {
                            String field = reader.nextName();
                            require(fields.add(field));
                            FilmRecipe.Param param = null;
                            for (FilmRecipe.Param p : FilmRecipe.Param.values()) {
                                if (p.key().equals(field)) param = p;
                            }
                            if (param == null) throw new IOException("Unsupported adjustment.");
                            values[param.ordinal()] = number(reader, param == FilmRecipe.Param.BRIGHTNESS ? 1 : 0);
                        }
                        reader.endObject();
                        require(fields.size() == values.length);
                        break;
                    default: throw new IOException("Unsupported format.");
                }
            }
            reader.endObject();
            require(keys.size() == 5 && name != null && reader.peek() == JsonToken.END_DOCUMENT);
            return new FilmRecipe(name, values);
        } catch (IllegalStateException | IllegalArgumentException | ArithmeticException e) {
            throw new IOException("Invalid recipe format or value.", e);
        }
    }

    private static int number(JsonReader reader, int scale) throws IOException {
        require(reader.peek() == JsonToken.NUMBER);
        String token = reader.nextString();
        require(token.matches("-?(0|[1-9][0-9]{0,3})(\\.[0-9]{1,8})?([eE][+-]?[0-9]{1,2})?"));
        return new BigDecimal(token).movePointRight(scale).intValueExact();
    }

    private static void require(boolean valid) throws IOException {
        if (!valid) throw new IOException("Unsupported recipe format or version.");
    }
}
