package dev.nmaeda.nx1camera;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

final class SaveReport {
    interface Output { void write(OutputStream stream) throws Exception; }
    interface Task { void run() throws Exception; }

    private final List<String> saved = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();

    void attempt(String name, Task task) {
        try {
            task.run();
            saved.add(name);
        } catch (Exception error) {
            errors.add(name + " save failed (" + error + ")");
        }
    }

    void warn(String message) { errors.add(message); }

    boolean complete() { return errors.isEmpty(); }

    String message() {
        String summary = saved.isEmpty() ? "No files saved."
                : String.join(", ", saved) + " saved";
        return complete() ? summary : summary + "\n" + String.join("\n", errors);
    }

    // ファイル名が既存データと重なっても上書きしない。作成後の失敗時だけ削除する。
    static void writeNew(File file, Output writer) throws Exception {
        OutputStream out = Files.newOutputStream(file.toPath(), StandardOpenOption.CREATE_NEW,
                StandardOpenOption.WRITE);
        try (OutputStream stream = out) {
            writer.write(stream);
        } catch (Exception error) {
            try {
                Files.deleteIfExists(file.toPath());
            } catch (IOException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }
}
