package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.CursorRemoteControlsPage;
import com.bitwig.extension.controller.api.NoteOccurrence;
import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.Parameter;
import com.bitwig.extension.controller.api.RemoteControl;
import com.bitwig.extension.controller.api.SettableIntegerValue;
import com.bitwig.extension.controller.api.StringArrayValue;
import com.bitwig.extension.controller.api.StringValue;
import java.lang.reflect.Proxy;
import java.util.IdentityHashMap;
import java.util.Map;

import static com.akai.fire.sequence.MulticlipTargetChecks.check;

public final class StepParameterLockChecks {
    public static void main(String[] args) {
        CursorRemoteControlsPage source = page("Sample Start", "Cutoff", "");
        CursorRemoteControlsPage destination = page("Start", "", "Decay");
        CursorRemoteControlsPage secondBank = page("FX Mix", "", "", "Drive", "Feedback", "", "", "Tone");
        Parameter start = StepParameterLocks.target(source, 0);
        Parameter cutoff = StepParameterLocks.target(source, 1);
        Parameter drive = StepParameterLocks.target(secondBank, 3);
        Parameter tone = StepParameterLocks.target(secondBank, 7);
        check(drive != tone && tone != null && StepParameterLocks.target(secondBank, 8) == null,
                "both four-knob ranges address different slots on the same page");
        Parameter copiedStart = StepParameterLocks.target(destination, 0);
        check(start != null && cutoff != null && StepParameterLocks.target(source, 2) == null,
                "only assigned slots are valid lock targets");
        check(StepParameterLocks.target(page(), 0) == null, "missing tagged page has no targets");

        Map<Parameter, Double> firstValues = new IdentityHashMap<>();
        Map<Parameter, Double> secondValues = new IdentityHashMap<>();
        NoteStep first = note(firstValues);
        NoteStep second = note(secondValues);
        check(NoteStepAccess.PITCH.applyDoubleIncrement(3, first) == 3 && first.transpose() == 3
                        && second.transpose() == 0,
                "Tune writes a pitch expression in semitones on the edited note only");
        check(StepParameterLocks.adjust(first, start, 25, false) == .25 && second.modulation(start) == 0,
                "parameter lock changes one note without touching the parameter base value");
        check(StepParameterLocks.adjust(first, cutoff, -150, false) == -1, "lock clamps to supported range");
        NoteSnapshot copied = NoteSnapshot.capture(first, start, cutoff, null);
        StepParameterLocks.adjust(first, start, 0, true);
        check(first.modulation(start) == 0 && first.modulation(cutoff) == -1, "reset clears only the chosen lock");
        StepParameterLocks.apply(second, copied.parameterLocks(), copiedStart, null, StepParameterLocks.target(destination, 2));
        check(second.modulation(copiedStart) == .25 && secondValues.size() == 1,
                "copy uses the destination's matching slots and skips missing mappings");
        check(NoteSnapshot.properties(first).parameterLocks().isEmpty(),
                "generic note-property reads do not depend on device remotes");
        var fx1 = new MulticlipTargetChecks.Api("FX 1").proxy(com.bitwig.extension.controller.api.Send.class);
        var fx2 = new MulticlipTargetChecks.Api("FX 2").proxy(com.bitwig.extension.controller.api.Send.class);
        StepParameterLocks.adjust(first, fx1, 50, false);
        check(first.modulation(fx1) == .5 && second.modulation(fx1) == 0,
                "a throw raises the send for only the edited note");
        StepParameterLocks.adjust(first, drive, -30, false);
        StepParameterLocks.adjust(first, tone, 10, false);
        Parameter[] targets = new Parameter[18];
        targets[0] = start;
        targets[1] = cutoff;
        targets[11] = drive;
        targets[15] = tone;
        targets[16] = fx1;
        targets[17] = fx2;
        NoteSnapshot withSend = NoteSnapshot.capture(first, targets);
        targets[0] = copiedStart;
        targets[1] = null;
        StepParameterLocks.apply(second, withSend.parameterLocks(), targets);
        check(second.modulation(drive) == -.3 && second.modulation(tone) == .1,
                "both halves of page two copy independently of page one and sends");
        check(second.modulation(fx1) == .5 && second.modulation(fx2) == 0 && second.modulation(copiedStart) == 0,
                "send locks keep separate snapshot slots from device locks");
        StepParameterLocks.adjust(first, fx1, 0, true);
        check(first.modulation(fx1) == 0 && second.modulation(fx1) == .5, "reset clears the source note alone");
        check(EncoderMode.PAD_MIX.nextPrimary() == EncoderMode.P_LOCKS
                        && EncoderMode.TRACK_REMOTES.nextPrimary() == EncoderMode.P_LOCKS_SECOND
                        && EncoderMode.P_LOCKS_SECOND.nextPrimary() == EncoderMode.NOTE
                        && EncoderMode.NOTE_REPEAT.nextPrimary() == EncoderMode.PAD_MIX,
                "the four lights cycle through pad mix, both modulation pages and note operators");
        check(EncoderMode.P_LOCKS.nextAlternate() == EncoderMode.TRACK_REMOTES
                        && EncoderMode.PAD_REMOTES_SHIFT.nextAlternate() == EncoderMode.P_LOCKS
                        && EncoderMode.P_LOCKS_SECOND.nextAlternate() == EncoderMode.TRACK_REMOTES_SECOND
                        && EncoderMode.TRACK_REMOTES_SECOND.nextAlternate() == EncoderMode.P_LOCKS_SECOND
                        && EncoderMode.NOTE.nextAlternate() == EncoderMode.NOTE_EXTENDED,
                "track/pad remotes and legacy note operators remain available as alternates");
        checkNamedPageSelection();
        System.out.println("Parameter lock checks passed: semitone pitch, per-note modulation, target guards, send isolation, reset, copy and mode navigation.");
    }

    private static void checkNamedPageSelection() {
        var index = new MulticlipTargetChecks.Api("index");
        index.value = 0;
        var name = new MulticlipTargetChecks.Api("name");
        name.value = "Overview";
        var names = new MulticlipTargetChecks.Api("names");
        names.value = new String[]{"Overview", "firelock2", "Filter", "firelock1"};
        var page = (CursorRemoteControlsPage) Proxy.newProxyInstance(CursorRemoteControlsPage.class.getClassLoader(),
                new Class<?>[]{CursorRemoteControlsPage.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "pageNames" -> names.proxy(StringArrayValue.class);
                    case "selectedPageIndex" -> index.proxy(SettableIntegerValue.class);
                    case "getName" -> name.proxy(StringValue.class);
                    default -> throw new AssertionError(method);
                });
        check(!StepParameterLocks.selectNamedPage(page, StepParameterLocks.Bank.MIXER) && index.value.equals(3),
                "Mixer locates firelock1 by name regardless of order");
        check(!StepParameterLocks.selectNamedPage(page, StepParameterLocks.Bank.MIXER),
                "wait for the actual remote page before exposing any target");
        name.value = "firelock1";
        check(StepParameterLocks.selectNamedPage(page, StepParameterLocks.Bank.MIXER), "named page is settled");
        check(!StepParameterLocks.selectNamedPage(page, StepParameterLocks.Bank.USER_1) && index.value.equals(1),
                "User 1 locates its own page");
        names.value = new String[]{"Overview"};
        check(!StepParameterLocks.selectNamedPage(page, StepParameterLocks.Bank.USER_1),
                "missing firelock2 cannot edit an unrelated page");
    }

    private static CursorRemoteControlsPage page(String... names) {
        var count = new MulticlipTargetChecks.Api("count");
        count.value = names.length == 0 ? 0 : 1;
        RemoteControl[] slots = new RemoteControl[names.length];
        for (int i = 0; i < slots.length; i++) {
            var target = new MulticlipTargetChecks.Api("target");
            target.node("exists").value = !names[i].isBlank();
            target.node("name").value = names[i];
            slots[i] = target.proxy(RemoteControl.class);
        }
        return (CursorRemoteControlsPage) Proxy.newProxyInstance(CursorRemoteControlsPage.class.getClassLoader(),
                new Class<?>[]{CursorRemoteControlsPage.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "pageCount" -> count.proxy(com.bitwig.extension.controller.api.IntegerValue.class);
                    case "getParameter" -> slots[(int) args[0]];
                    case "getParameterCount" -> slots.length;
                    default -> throw new AssertionError(method);
                });
    }

    private static NoteStep note(Map<Parameter, Double> amounts) {
        double[] pitch = {0};
        return (NoteStep) Proxy.newProxyInstance(NoteStep.class.getClassLoader(), new Class<?>[]{NoteStep.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "modulation" -> amounts.getOrDefault((Parameter) args[0], 0.0);
                    case "setModulation" -> { amounts.put((Parameter) args[0], (double) args[1]); yield null; }
                    case "transpose" -> pitch[0];
                    case "setTranspose" -> { pitch[0] = (double) args[0]; yield null; }
                    case "occurrence" -> NoteOccurrence.ALWAYS;
                    default -> {
                        if (method.getReturnType() == boolean.class) yield false;
                        if (method.getReturnType() == int.class) yield 0;
                        if (method.getReturnType() == double.class) yield 0.0;
                        throw new AssertionError(method);
                    }
                });
    }
}
