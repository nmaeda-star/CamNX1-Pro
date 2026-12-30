package dev.nmaeda.nx1camera;

import java.util.HashSet;
import java.util.Set;

/** メインスレッド専用。画面の再生成をまたいでも撮影中・保存中の合計枚数を制限する。 */
final class CaptureSlots {
    private final Set<Long> orders = new HashSet<>();
    private final int capacity;
    private Runnable observer;

    CaptureSlots(long heapBytes) {
        // NX1: 入力2枚と処理中の出力1枚で約87 MiB。小さいヒープでは単写。
        capacity = heapBytes >= 192L * 1024 * 1024 ? 2 : 1;
    }

    boolean full() { return orders.size() >= capacity; }
    int count() { return orders.size(); }

    boolean reserve(long order) {
        return !full() && orders.add(order);
    }

    void release(long order) {
        if (orders.remove(order) && observer != null) observer.run();
    }

    void observe(Runnable callback) { observer = callback; }
    void detach(Runnable callback) {
        if (observer == callback) observer = null;
    }
}
