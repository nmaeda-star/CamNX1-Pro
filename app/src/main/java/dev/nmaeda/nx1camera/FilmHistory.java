package dev.nmaeda.nx1camera;

import java.util.ArrayDeque;
import java.util.Deque;

/** 1回のドラッグを1操作として記録。プリセットを選び直しても元に戻せる。 */
final class FilmHistory {
    private static final int LIMIT = 60;
    private final Deque<FilmRecipe> past = new ArrayDeque<>(), future = new ArrayDeque<>();
    private FilmRecipe current;

    FilmHistory(FilmRecipe initial) { current = initial; }
    FilmRecipe current() { return current; }
    boolean canUndo() { return !past.isEmpty(); }
    boolean canRedo() { return !future.isEmpty(); }

    void set(FilmRecipe next) {
        if (next.sameLook(current) && next.name.equals(current.name)) return;
        if (past.size() == LIMIT) past.removeFirst();
        past.addLast(current);
        future.clear();
        current = next;
    }

    void undo() {
        if (!canUndo()) return;
        future.addLast(current);
        current = past.removeLast();
    }

    void redo() {
        if (!canRedo()) return;
        past.addLast(current);
        current = future.removeLast();
    }
}
