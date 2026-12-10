package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.BooleanValue;
import com.bitwig.extension.controller.api.ControllerHost;
import com.bitwig.extension.controller.api.CursorTrack;
import com.bitwig.extension.controller.api.PinnableCursorClip;

/** Unpaged view of all drum notes in the selected launcher clip. */
final class DrumClipWindow {
    private static final int CAPACITY = 768; // 64 beats at the smallest grid, 1/32 triplets.
    static final double MAX_BEATS = 64;
    private final ControllerHost host;
    private final PinnableCursorClip source;
    final PinnableCursorClip clip;
    private final BooleanValue sameClip;
    private final int firstKey;
    private final int keyCount;
    private double grid = .25;
    private int firstStep;
    private int steps;
    private long revision;
    private boolean settled;

    DrumClipWindow(ControllerHost host, CursorTrack track, PinnableCursorClip source) {
        this(host, source, track.createLauncherCursorClip("FIRE_RACK_TIMING", "Fire rack timing", CAPACITY, 128),
                0, 128);
    }

    static DrumClipWindow child(ControllerHost host, CursorTrack track, String id, int pitch) {
        PinnableCursorClip clip = track.createLauncherCursorClip(id, "Fire child groove", CAPACITY, 1);
        return new DrumClipWindow(host, clip, clip, pitch, 1);
    }

    private DrumClipWindow(ControllerHost host, PinnableCursorClip source, PinnableCursorClip clip,
                           int firstKey, int keyCount) {
        this.host = host;
        this.source = source;
        this.clip = clip;
        this.firstKey = firstKey;
        this.keyCount = keyCount;
        sameClip = clip == source ? null : clip.createEqualsValue(source);
        clip.exists().markInterested();
        clip.clipLauncherSlot().isRecording().markInterested();
        source.getLoopStart().markInterested();
        source.getLoopLength().markInterested();
        source.exists().addValueObserver(value -> refresh());
        source.getLoopStart().addValueObserver(value -> refresh());
        source.getLoopLength().addValueObserver(value -> refresh());
        source.getTrack().position().addValueObserver(value -> refresh());
        source.clipLauncherSlot().sceneIndex().addValueObserver(value -> refresh());
        if (sameClip != null) sameClip.addValueObserver(value -> refresh());
        refresh();
    }

    private boolean matchesSource() { return sameClip == null || sameClip.get(); }

    void grid(double resolution) {
        if (grid != resolution) {
            grid = resolution;
            refresh();
        }
    }

    void refresh() {
        settled = false;
        long ticket = ++revision;
        if (!source.exists().get() || !matchesSource()) return;
        double start = source.getLoopStart().get() / grid;
        double length = source.getLoopLength().get() / grid;
        steps = (int) Math.round(length);
        if (start < 0 || Math.abs(start - Math.rint(start)) > 1e-8
                || Math.abs(length - steps) > 1e-8 || steps < 1 || steps > CAPACITY
                || source.getLoopLength().get() > MAX_BEATS) return;
        firstStep = (int) Math.round(start);
        clip.scrollToKey(firstKey);
        clip.setStepSize(grid);
        clip.scrollToStep(firstStep);
        host.scheduleTask(() -> {
            if (ticket == revision) settled = true;
        }, 100);
    }

    boolean ready() { return settled && source.exists().get() && clip.exists().get() && matchesSource(); }
    boolean recording() { return clip.clipLauncherSlot().isRecording().get(); }
    int firstKey() { return firstKey; }
    int keyCount() { return keyCount; }
    int steps() { return steps; }
    int firstStep() { return firstStep; }
    double grid() { return grid; }
    double loopStart() { return firstStep * grid; }
    double loopLength() { return steps * grid; }
    long revision() { return revision; }
}
