package dev.nmaeda.nx1camera;

import org.junit.Test;
import static org.junit.Assert.*;

public class FilmHistoryTest {
    @Test public void undoBranchAndReset() {
        FilmHistory history = new FilmHistory(FilmRecipe.ORIGINAL);
        history.set(FilmRecipe.ORIGINAL);
        assertFalse(history.canUndo());
        history.set(FilmRecipe.PRESETS.get(2));
        history.set(FilmRecipe.ORIGINAL);
        history.undo();
        assertEquals("Natural", history.current().name);
        history.redo();
        assertSame(FilmRecipe.ORIGINAL, history.current());
        history.undo();
        history.set(history.current().named("試作"));
        assertFalse(history.canRedo());
        history.undo();
        assertEquals("Natural", history.current().name);
    }
}
