package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.NoteInput;
import com.bitwig.extension.controller.api.Track;
import java.util.Arrays;
import java.util.function.Consumer;

/** Native physical pad input, with a separate direct-rack diagnostic. */
final class DrumPadNoteInput {
    private final Track rack;
    private final boolean group;
    private final Consumer<String> diagnostic;
    private final int[] sounding = new int[16];
    private final boolean[] noteOn = new boolean[16];
    private final NoteRepeatInput repeatInput;
    private final long[] generation = new long[16];
    private boolean active;
    private boolean ready;
    private boolean enabled;
    private int offset = 36;

    DrumPadNoteInput(NoteInput input, Track rack, boolean group, NoteRepeatInput repeatInput, Consumer<String> diagnostic) {
        this.repeatInput = repeatInput;
        this.rack = rack;
        this.group = group;
        this.diagnostic = diagnostic;
        Arrays.fill(sounding, -1);
        Integer[] blocked = new Integer[128];
        Arrays.fill(blocked, -1);
        // Select and BROWSER enable native mapping before physical pad events.
        input.setKeyTranslationTable(blocked);
        input.setShouldConsumeEvents(false);
        // The explicit rack route must not also play the selected child via All Inputs.
        input.includeInAllInputs().set(false);
    }

    NoteRepeatInput repeatInput() { return repeatInput; }

    void activate() {
        active = true;
        if (!group) rackReady();
    }

    void rackReady() {
        if (!active) return;
        stopAll();
        ready = rack.exists().get();
        if (ready) repeatInput.attach();
        repeatInput.context(active && enabled && ready, offset);
        diagnostic.accept("PAD_AUDITION_TARGET ready=" + ready + " name=" + rack.name().get());
    }

    void suspend() {
        stopAll();
        repeatInput.detach();
        ready = false;
    }

    void deactivate() {
        suspend();
        active = false;
        enabled = false;
    }

    void update(boolean enabled, int offset) {
        // Child lanes use fixed pitches even as the device pad bank scrolls.
        if (group) offset = MulticlipTarget.FIRST_NOTE;
        if (!enabled || offset != this.offset) stopAll();
        this.enabled = enabled;
        this.offset = offset;
        repeatInput.context(active && enabled && ready, offset);
    }

    void pad(int index, boolean pressed) {
        if (index < 0 || index >= sounding.length) return;
        if (!pressed) { repeatInput.pad(index, false); return; }
        if (!active || !enabled || !ready || !rack.exists().get()) {
            diagnostic.accept("PAD_AUDITION_SKIP pad=" + index + " active=" + active
                    + " enabled=" + enabled + " ready=" + ready + " exists=" + rack.exists().get());
            return;
        }
        // The original, timestamped MIDI event already plays through NoteInput.
        // Never retrigger it from the later hardware-surface callback.
        stop(index);
        repeatInput.pad(index, true);
    }

    private void stop(int index) {
        generation[index]++;
        int pitch = sounding[index];
        if (pitch < 0) return;
        release(index);
        sounding[index] = -1;
        diagnostic.accept("PAD_DIAGNOSTIC_OFF pitch=" + pitch);
    }

    private void fire(int index, int velocity) {
        release(index);
        rack.startNote(sounding[index], velocity);
        noteOn[index] = true;
    }

    private void release(int index) {
        if (noteOn[index]) rack.stopNote(sounding[index], 0);
        noteOn[index] = false;
    }

    void stopAll() {
        repeatInput.release();
        for (int i = 0; i < sounding.length; i++) stop(i);
    }

    Runnable testC1(int velocity) {
        if (!active || !ready || !rack.exists().get()) return null;
        stopAll();
        sounding[0] = 36;
        fire(0, velocity);
        diagnostic.accept("PAD_AUDITION_TEST C1 target=" + rack.name().get());
        long ticket = generation[0];
        return () -> { if (generation[0] == ticket) stop(0); };
    }
}
