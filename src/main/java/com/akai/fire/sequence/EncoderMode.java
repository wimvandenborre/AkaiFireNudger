package com.akai.fire.sequence;

import com.akai.fire.lights.BiColorLightState;
import com.bitwig.extension.controller.api.CursorRemoteControlsPage;
import com.bitwig.extension.controller.api.Parameter;

public enum EncoderMode {
    PAD_MIX(BiColorLightState.MODE_CHANNEL, "1: Level\n2: Pan\n3: FX 1\n4: FX 2", new EncoderAccess[]{}),
    P_LOCKS(BiColorLightState.MODE_MIXER, "firelock1", new EncoderAccess[]{}),
    P_LOCKS_SECOND(BiColorLightState.MODE_USER1, "firelock2", new EncoderAccess[]{}),
    TRACK_REMOTES(BiColorLightState.MODE_MIXER, "Track Remotes", new EncoderAccess[]{}),
    PAD_REMOTES(BiColorLightState.MODE_MIXER, "Pad Remotes 1-4", new EncoderAccess[]{}),
    PAD_REMOTES_SHIFT(BiColorLightState.MODE_MIXER, "Pad Remotes 5-8", new EncoderAccess[]{}),
    TRACK_REMOTES_SECOND(BiColorLightState.MODE_USER1, "Track Remotes 2", new EncoderAccess[]{}),
    NOTE(BiColorLightState.MODE_USER2, "1: Velocity\n2: Chance\n3: Repeats\n4: Pitch",
            new EncoderAccess[]{NoteStepAccess.VELOCITY, NoteStepAccess.CHANCE, NoteStepAccess.REPEATS, NoteStepAccess.PITCH}),
    NOTE_EXTENDED(BiColorLightState.MODE_USER2, "1: Velocity Spread\n2: Pressure\n3: Length\n4: Occurrence",
            new EncoderAccess[]{NoteStepAccess.VELOCITY_SPREAD, NoteStepAccess.PRESSURE,
                    NoteStepAccess.DURATION, NoteStepAccess.OCCURENCE}),
    NOTE_REPEAT(BiColorLightState.MODE_USER2, "1: Repeat Curve\n2: Repeat Vel Curve\n3: Repeat Vel End\n4: Occurrence",
            new EncoderAccess[]{NoteStepAccess.REPEATCURVE, NoteStepAccess.REPEAT_VEL_CRV,
                    NoteStepAccess.REPEAT_VEL_END, NoteStepAccess.OCCURENCE});

    StepParameterLocks.Bank lockBank() {
        return switch (this) {
            case P_LOCKS -> StepParameterLocks.Bank.MIXER;
            case P_LOCKS_SECOND -> StepParameterLocks.Bank.USER_1;
            default -> null;
        };
    }

    EncoderMode nextPrimary() {
        return switch (this) {
            case PAD_MIX -> P_LOCKS;
            case P_LOCKS, TRACK_REMOTES, PAD_REMOTES, PAD_REMOTES_SHIFT -> P_LOCKS_SECOND;
            case P_LOCKS_SECOND, TRACK_REMOTES_SECOND -> NOTE;
            case NOTE, NOTE_EXTENDED, NOTE_REPEAT -> PAD_MIX;
        };
    }

    EncoderMode nextAlternate() {
        return switch (this) {
            case P_LOCKS -> TRACK_REMOTES;
            case TRACK_REMOTES -> PAD_REMOTES;
            case PAD_REMOTES -> PAD_REMOTES_SHIFT;
            case PAD_REMOTES_SHIFT -> P_LOCKS;
            case P_LOCKS_SECOND -> TRACK_REMOTES_SECOND;
            case TRACK_REMOTES_SECOND -> P_LOCKS_SECOND;
            case NOTE -> NOTE_EXTENDED;
            case NOTE_EXTENDED -> NOTE_REPEAT;
            case NOTE_REPEAT -> NOTE;
            default -> this;
        };
    }

    private final BiColorLightState state;
    private final String info;
    private final EncoderAccess[] assignments;

    EncoderMode(final BiColorLightState state, final String info, final EncoderAccess[] assignments) {
        this.state = state;
        this.info = info;
        this.assignments = assignments;
    }

    public EncoderAccess[] getAssignments() {
        return assignments;
    }

    public BiColorLightState getState() {
        return state;
    }

    public String getInfo() {
        return info;
    }

    public String getDynamicInfo(final CursorRemoteControlsPage remotePage) {
        if (remotePage == null) {
            return info; // Fallback to the static string if no remote page is available
        }
        StringBuilder sb = new StringBuilder();
        int startIndex = (this == PAD_REMOTES_SHIFT) ? 4 : 0;
        int displayCount = 4; // We always want to show 4 parameters.
        for (int i = startIndex; i < startIndex + displayCount; i++) {
            // Make sure we don't exceed the available parameters
            if (i < remotePage.getParameterCount()) {
                Parameter param = remotePage.getParameter(i);
                String name = param.name().get();
                sb.append((i - startIndex + 1) + ": " + name);
                if (i < startIndex + displayCount - 1) {
                    sb.append("\n");
                }
            }
        }
        return sb.toString();
    }


}