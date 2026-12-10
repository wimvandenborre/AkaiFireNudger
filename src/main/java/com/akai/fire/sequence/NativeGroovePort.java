package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.ControllerHost;
import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.Transport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

/** Reads one rack clip and moves each onset within its existing Bitwig step. */
final class NativeGroovePort implements GrooveSession.Port {
    private static final double READBACK_TOLERANCE = 1e-8;
    private record Cell(int channel, int step, int pitch) {
        int key() { return (step * 128 + pitch) * 16 + channel; }
        static Cell fromKey(int key) { return new Cell(key % 16, key / 2048, key / 16 % 128); }
    }

    private final ControllerHost host;
    private final DrumClipWindow window;
    private final Transport transport;
    private final Set<Integer> occupied = new TreeSet<>();
    private final Map<Cell, String> ids = new HashMap<>();
    private final Map<Cell, Double> writtenStarts = new HashMap<>();
    private Object binding;
    private long revision;
    private long nextId;

    NativeGroovePort(ControllerHost host, DrumClipWindow window) {
        this.host = host;
        this.window = window;
        transport = host.createTransport();
        transport.isPlaying().markInterested();
        window.clip.addNoteStepObserver(note -> {
            if (binding == null || revision != window.revision() || note.x() < 0 || note.x() >= window.steps()) return;
            Cell cell = new Cell(note.channel(), note.x(), window.firstKey() + note.y());
            if (note.state() == NoteStep.State.NoteOn) occupied.add(cell.key());
            else {
                occupied.remove(cell.key());
                writtenStarts.remove(cell);
            }
        });
    }

    @Override
    public void capture(Consumer<GrooveSession.Read> complete, Consumer<String> failure) {
        release();
        if (!window.ready() || window.recording()) {
            failure.accept("Select a ready, aligned drum clip (max 64 beats)");
            return;
        }
        binding = new Object();
        revision = window.revision();
        for (int step = 0; step < window.steps(); step++) {
            for (int row = 0; row < window.keyCount(); row++) {
                for (int channel = 0; channel < 16; channel++) {
                    if (window.clip.getStep(channel, step, row).state() == NoteStep.State.NoteOn)
                        occupied.add(new Cell(channel, step, window.firstKey() + row).key());
                }
            }
        }
        read(complete, failure);
    }

    @Override
    public void read(Consumer<GrooveSession.Read> complete, Consumer<String> failure) {
        if (!valid()) {
            failure.accept("Drum clip or grid changed");
            return;
        }
        var notes = new ArrayList<GrooveEngine.Note>();
        for (int key : occupied) {
            Cell cell = Cell.fromKey(key);
            NoteStep step = getStep(cell);
            if (step.state() != NoteStep.State.NoteOn) continue;
            NoteSnapshot properties = NoteSnapshot.properties(step);
            double beat = observedStart(cell, step);
            notes.add(new GrooveEngine.Note(ids.computeIfAbsent(cell, address -> Long.toString(++nextId)),
                    beat, properties.duration(), cell.pitch(), cell.channel(), Map.of("scalarSnapshot", properties),
                    beat < window.loopStart() || beat >= window.loopStart() + window.loopLength()));
        }
        var capabilities = new GrooveSafety.Capabilities(NativeNudge.STEP_BEATS, window.grid(),
                true, true, true, true, true, true, true, true);
        complete.accept(new GrooveSession.Read(binding, "Drum clip", window.loopStart(), window.loopLength(),
                notes, capabilities, transport.isPlaying().get(), window.recording(), ""));
    }

    @Override
    public void move(GrooveSafety.Move move) {
        if (!valid() || window.recording()) throw new IllegalStateException("Drum clip changed or is recording");
        GrooveEngine.Note from = move.from();
        GrooveEngine.Note to = move.to();
        int anchor = (int) Math.floor((from.start() - window.loopStart()) / window.grid() + .5);
        Cell cell = new Cell(from.channel(), anchor, from.pitch());
        NoteStep step = getStep(cell);
        if (!from.id().equals(ids.get(cell)) || step.state() != NoteStep.State.NoteOn
                || observedStart(cell, step) != from.start()
                || !NoteSnapshot.properties(step).equals(from.properties().get("scalarSnapshot")))
            throw new IllegalStateException("Note changed before groove write");
        if (from.start() == to.start()) {
            step.setVelocity(GrooveVelocity.value(to));
        } else {
            double offset = (to.start() - anchorBeat(cell)) / window.grid();
            if (offset < -.5 || offset >= .5) throw new IllegalStateException("Groove crosses the native step boundary");
            step.setOffset(offset);
            writtenStarts.put(cell, to.start());
        }
    }

    @Override
    public void adopt(List<GrooveEngine.Note> notes) {
        Set<String> surviving = GrooveSafety.index(notes).keySet();
        ids.values().retainAll(surviving);
    }

    private boolean valid() { return binding != null && window.ready() && window.revision() == revision; }
    private NoteStep getStep(Cell cell) { return window.clip.getStep(cell.channel(), cell.step(), cell.pitch() - window.firstKey()); }
    private double anchorBeat(Cell cell) { return (window.firstStep() + cell.step()) * window.grid(); }

    private double observedStart(Cell cell, NoteStep step) {
        double start = anchorBeat(cell) + step.offset() * window.grid();
        Double expected = writtenStarts.get(cell);
        // A triplet grid can introduce roundoff when converting from beats to offsets and back.
        return expected != null && Math.abs(start - expected) < READBACK_TOLERANCE ? expected : start;
    }

    @Override public void schedule(Runnable work, int millis) { host.scheduleTask(work, millis); }
    @Override public void release() { binding = null; occupied.clear(); ids.clear(); writtenStarts.clear(); }
}
