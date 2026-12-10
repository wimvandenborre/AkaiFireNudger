package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.NoteStep;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class NativeNudge {
    static final double STEP_BEATS = 1.0 / 64;
    private static final double EPSILON = 1e-9;
    private static final long READBACK_TIMEOUT_NS = 500_000_000;
    private record Address(int channel, int step, int pitch) {}
    private record Pending(double target, Set<Double> expected, long writtenAt) {}

    private final DrumClipWindow window;
    private final Map<Address, Integer> gesture = new HashMap<>();
    private final Map<Address, Pending> pending = new HashMap<>();
    private long revision = -1;
    private int pitch = -1;
    private boolean limited;

    NativeNudge(DrumClipWindow window) { this.window = window; }

    void focus(int note) {
        pitch = note;
        resetSelection();
    }

    void resetSelection() { gesture.clear(); }
    boolean wasLimited() { return limited; }

    String offsetText() {
        int min = gesture.values().stream().mapToInt(Integer::intValue).min().orElse(0);
        int max = gesture.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return signed(min) + (min == max ? "" : ".." + signed(max)) + "/64 beat";
    }

    private static String signed(int value) { return value > 0 ? "+" + value : Integer.toString(value); }

    int move(int direction, Set<Integer> held, int pageStart) {
        limited = false;
        if (held.isEmpty()) return 0;
        if (!window.ready() || window.recording() || pitch < 0 || pitch > 127) return -1;
        if (revision != window.revision()) {
            revision = window.revision();
            pending.clear();
            resetSelection();
        }
        int moved = 0;
        int nudge = Integer.signum(direction);
        long now = System.nanoTime();
        pending.values().removeIf(value -> now - value.writtenAt() > READBACK_TIMEOUT_NS);
        for (int step = 0; step < window.steps(); step++) {
            if (!held.contains(window.firstStep() + step - pageStart)) continue;
            for (int channel = 0; channel < 16; channel++) {
                NoteStep note = window.clip.getStep(channel, step, pitch);
                if (note.state() != NoteStep.State.NoteOn) continue;
                Address address = new Address(channel, step, pitch);
                Pending previous = pending.get(address);
                double observed = note.offset();
                double offset = observed;
                Set<Double> expected = new HashSet<>();
                if (previous != null && !close(observed, previous.target())
                        && previous.expected().stream().anyMatch(value -> close(value, observed))) {
                    offset = previous.target();
                    expected.addAll(previous.expected());
                }
                expected.add(observed);
                expected.add(offset);
                gesture.putIfAbsent(address, 0);
                double next = offset + nudge * STEP_BEATS / window.grid();
                if (!withinLimit(offset, next)) { limited = true; continue; }
                note.setOffset(next);
                pending.put(address, new Pending(next, expected, now));
                gesture.merge(address, nudge, Integer::sum);
                moved++;
            }
        }
        return moved;
    }

    static boolean withinLimit(double offset, double next) {
        return next >= -.5 && next < .5
                && (Math.abs(next) <= .4 + EPSILON || Math.abs(next) < Math.abs(offset) - EPSILON);
    }

    private static boolean close(double a, double b) { return Math.abs(a - b) <= EPSILON; }
}
