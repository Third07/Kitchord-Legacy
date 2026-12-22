package com.music.kitchordlegacy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

/** The order of songs to play. No Android code, so it can be tested. */
final class PlayQueue {
    final ArrayList<Track> items = new ArrayList<Track>();
    private final ArrayList<Track> unshuffled = new ArrayList<Track>();
    private final HashSet<Track> suggested = new HashSet<Track>(); // added by autoplay
    int index = -1;
    boolean shuffle;

    Track current() { return index >= 0 && index < items.size() ? items.get(index) : null; }
    boolean isSuggested(Track t) { return suggested.contains(t); }
    boolean hasNext() { return index >= 0 && index + 1 < items.size(); }
    Track next() { return hasNext() ? items.get(index + 1) : null; }

    void set(List<Track> list, int start) {
        items.clear();
        unshuffled.clear();
        suggested.clear();
        items.addAll(list);
        unshuffled.addAll(list);
        index = items.isEmpty() ? -1 : Math.max(0, Math.min(start, items.size() - 1));
        if (shuffle) shuffleRest();
    }

    void playNext(Track song) {
        Track t = song.copy(); // the same song may be queued twice
        Track playing = current();
        items.add(index + 1, t);
        unshuffled.add(playing == null ? unshuffled.size() : unshuffled.indexOf(playing) + 1, t);
        keepOrder();
    }

    /** Songs the user adds go ahead of autoplay suggestions. */
    void add(Track song) {
        Track t = song.copy();
        int at = index + 1;
        while (at < items.size() && !suggested.contains(items.get(at))) at++;
        items.add(at, t);
        unshuffled.add(t);
        keepOrder();
    }

    void suggest(List<Track> found) {
        HashSet<String> have = new HashSet<String>();
        for (Track t : items) have.add(t.key());
        for (Track t : found) {
            if (!have.add(t.key())) continue;
            items.add(t);
            unshuffled.add(t);
            suggested.add(t);
        }
    }

    /** Removes the suggestions that haven't played yet. */
    void dropSuggested() {
        for (int i = items.size() - 1; i > index; i--)
            if (suggested.contains(items.get(i))) unshuffled.remove(items.remove(i));
    }

    boolean remove(int i) {
        if (i < 0 || i >= items.size() || i == index) return false;
        unshuffled.remove(items.remove(i));
        if (i < index) index--;
        return true;
    }

    void move(int from, int to) {
        if (from < 0 || to < 0 || from >= items.size() || to >= items.size() || from == to) return;
        Track playing = current();
        int playingAt = index;
        items.add(to, items.remove(from));
        keepOrder();
        if (from == playingAt) index = to;
        else if (playing != null) {
            if (from < playingAt && to >= playingAt) index--;
            else if (from > playingAt && to <= playingAt) index++;
        }
    }

    /** Without shuffle, what you see is the real order. */
    private void keepOrder() {
        if (shuffle) return;
        unshuffled.clear();
        unshuffled.addAll(items);
    }

    /** Puts back a saved queue exactly as it was. */
    void restore(List<Track> list, List<Track> auto, int at) {
        items.clear();
        unshuffled.clear();
        suggested.clear();
        items.addAll(list);
        unshuffled.addAll(list);
        suggested.addAll(auto);
        index = items.isEmpty() ? -1 : Math.max(0, Math.min(at, items.size() - 1));
    }

    void setShuffle(boolean on) {
        shuffle = on;
        Track t = current();
        if (t == null) return;
        if (on) shuffleRest();
        else {
            items.clear();
            items.addAll(unshuffled);
            index = items.indexOf(t);
        }
    }

    private void shuffleRest() {
        if (current() == null) return;
        Track t = items.remove(index);
        Collections.shuffle(items);
        items.add(0, t);
        index = 0;
    }
}
