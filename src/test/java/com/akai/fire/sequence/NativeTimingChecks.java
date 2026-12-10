package com.akai.fire.sequence;

import com.bitwig.extension.callback.NoteStepChangedCallback;
import com.bitwig.extension.controller.api.*;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static com.akai.fire.sequence.MulticlipTargetChecks.*;

public final class NativeTimingChecks {
    private record Address(int channel, int step, int pitch) {}

    private static final class Hit {
        double offset;
        double requested;
        double velocity = .75;
    }

    private static final class Rack extends Api {
        private final Map<Address, Hit> hits = new HashMap<>();
        private NoteStepChangedCallback observer;

        Rack() { super("rack"); }

        Hit add(int channel, int step, int pitch) {
            var address = new Address(channel, step, pitch);
            var hit = new Hit();
            hits.put(address, hit);
            if (observer != null) observer.noteStepChanged(note(address));
            return hit;
        }

        void remove(Address address) {
            hits.remove(address);
            observer.noteStepChanged(note(address));
        }

        private NoteStep note(Address address) {
            return (NoteStep) Proxy.newProxyInstance(NoteStep.class.getClassLoader(), new Class<?>[]{NoteStep.class},
                    (proxy, method, args) -> {
                        Hit hit = hits.get(address);
                        return switch (method.getName()) {
                            case "state" -> hit == null ? NoteStep.State.Empty : NoteStep.State.NoteOn;
                            case "channel" -> address.channel();
                            case "x" -> address.step();
                            case "y" -> address.pitch();
                            case "offset" -> hit.offset;
                            case "setOffset" -> { hit.requested = (double) args[0]; yield null; }
                            case "velocity" -> hit.velocity;
                            case "setVelocity" -> { hit.velocity = (double) args[0]; yield null; }
                            case "duration" -> .1;
                            case "occurrence" -> NoteOccurrence.ALWAYS;
                            default -> {
                                if (method.getReturnType() == boolean.class) yield false;
                                if (method.getReturnType() == int.class) yield 0;
                                if (method.getReturnType() == double.class) yield 0.0;
                                throw new AssertionError(method);
                            }
                        };
                    });
        }

        @Override public Object invoke(Object proxy, Method method, Object[] args) {
            return switch (method.getName()) {
                case "addNoteStepObserver" -> { observer = (NoteStepChangedCallback) args[0]; yield null; }
                case "getStep" -> note(new Address((int) args[0], (int) args[1], (int) args[2]));
                case "moveStep", "clearStep", "setStep" -> throw new AssertionError("Timing must edit offsets in place");
                default -> super.invoke(proxy, method, args);
            };
        }
    }

    public static void main(String[] args) {
        Api source = new Api("source");
        var rack = new Rack();
        setClip(source, 1, 0, true);
        setClip(rack, 1, 0, true);
        source.node("getLoopStart").value = 4.0;
        source.node("getLoopLength").value = 12.0;
        rack.node("createEqualsValue").value = true;
        ControllerHost host = new Api("host").proxy(ControllerHost.class);
        CursorTrack track = (CursorTrack) Proxy.newProxyInstance(CursorTrack.class.getClassLoader(),
                new Class<?>[]{CursorTrack.class}, (p, method, values) -> rack.proxy(PinnableCursorClip.class));
        DrumClipWindow window = new DrumClipWindow(host, track, source.proxy(PinnableCursorClip.class));
        NativeNudge nudge = new NativeNudge(window);
        nudge.focus(38);
        check(nudge.move(1, Set.of(0), 16) == -1, "wait for the full loop cursor");
        drain();

        Hit early = rack.add(2, 0, 38);
        Hit offPage = rack.add(5, 33, 38);
        Hit kick = rack.add(9, 33, 36);
        check(nudge.move(-1, Set.of(0), 16) == 1 && early.requested == -.0625, "first held step gets a native early offset");
        check(nudge.move(1, Set.of(1), 48) == 1 && offPage.requested == .0625 && kick.requested == 0,
                "page two maps to the correct absolute step and selected pitch");
        nudge.resetSelection();
        for (int i = 0; i < 5; i++) check(nudge.move(1, Set.of(1), 48) == 1, "rapid nudges accumulate before readback");
        check(offPage.requested == .375 && nudge.move(1, Set.of(1), 48) == 0 && nudge.wasLimited(),
                "six default-grid nudges reach the persistent 40% limit");
        early.offset = early.requested;
        offPage.offset = offPage.requested;
        nudge.resetSelection();
        check(nudge.move(-1, Set.of(), 48) == 0 && nudge.offsetText().equals("0/64 beat")
                && early.requested == -.0625 && offPage.requested == .375 && kick.requested == 0,
                "an empty selection no longer nudges the whole loop");
        rack.node("clipLauncherSlot").node("isRecording").value = true;
        check(nudge.move(1, Set.of(1), 48) == -1, "recording clip cannot be nudged");
        rack.node("clipLauncherSlot").node("isRecording").value = false;

        var groove = new NativeGroovePort(host, window);
        GrooveSession.Read[] read = new GrooveSession.Read[1];
        groove.capture(value -> read[0] = value, NativeTimingChecks::fail);
        check(read[0].notes().size() == 3, "single rack capture reads multiple pitches and MIDI channels");
        GrooveEngine.Note before = read[0].notes().stream().filter(n -> n.pitch() == 36).findFirst().orElseThrow();
        GrooveEngine.Note after = before.at(before.start() + 1.0 / 64);
        groove.move(new GrooveSafety.Move(before, after));
        check(kick.requested == .0625 && kick.velocity == .75, "groove uses native offsets and keeps velocity");
        kick.offset = kick.requested;
        groove.read(value -> read[0] = value, NativeTimingChecks::fail);
        check(read[0].notes().contains(after), "native timing readback retains stable note identity");
        groove.move(new GrooveSafety.Move(after, GrooveVelocity.with(after, .5)));
        check(kick.velocity == .5, "optional groove velocity uses the same note address");
        rack.remove(new Address(9, 33, 36));
        rack.add(13, 35, 40);
        groove.read(value -> read[0] = value, NativeTimingChecks::fail);
        check(read[0].notes().size() == 3 && read[0].notes().stream().anyMatch(n -> n.pitch() == 40)
                && read[0].notes().stream().noneMatch(n -> n.pitch() == 36), "live edits refresh the clip-wide groove scope");

        rack.node("createEqualsValue").publish(false);
        check(nudge.move(1, Set.of(1), 48) == -1, "clip switch blocks stale writes");
        groove.read(value -> fail("stale groove read succeeded"), error -> check(!error.isEmpty(), "stale groove read rejected"));
        System.out.println("Native timing checks passed: held-only gestures, page and channel isolation, rapid readback, cap, groove and clip guards.");
    }

    private static void fail(String error) { throw new AssertionError(error); }
}
