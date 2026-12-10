package com.akai.fire.sequence;

import com.akai.fire.AkaiFireDrumSeqExtension;
import com.akai.fire.NoteAssign;
import com.akai.fire.ViewCursorControl;
import com.akai.fire.control.BiColorButton;
import com.akai.fire.control.RgbButton;
import com.akai.fire.display.DisplayInfo;
import com.akai.fire.display.DisplayTarget;
import com.akai.fire.display.OledDisplay.TextJustification;
import com.akai.fire.lights.BiColorLightState;
import com.akai.fire.lights.RgbLigthState;
import com.akai.fire.sequence.NoteAction.Type;
import com.akai.fire.utils.PatternButtons;
import com.bitwig.extension.api.Color;
import com.bitwig.extension.controller.api.*;
import com.bitwig.extensions.framework.Layer;
import com.bitwig.extensions.framework.values.BooleanValueObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PadHandler {

    final DrumSequenceMode parent;
    private final PinnableCursorClip cursorClip;
    private final DrumPadNoteInput padInput;
    private final DrumPadBank padBank;
    private final Map<StepParameterLocks.Bank, CursorRemoteControlsPage> childLockPages;
    private final DrumPadBank childPadBank;
    private final Send[] childSends;

    private final NoteRepeatHandler noteRepeatHandler;

    private final List<PadContainer> pads = new ArrayList<>();
    private final Set<Integer> padsHeld = new HashSet<>();

    RgbLigthState currentPadColor = RgbLigthState.PURPLE;

    PadContainer selectedPad;
    int selectedPadIndex = -1;
    private int drumScrollOffset;

    private final BooleanValueObject[] playing = new BooleanValueObject[16];

    private final DrumPadActivity activity = new DrumPadActivity();
    private final DisplayTarget displayTarget;
    private final DisplayInfo padDisplayInfo;

    public PadHandler(final AkaiFireDrumSeqExtension driver, final DrumSequenceMode parent, final Layer mainLayer,
                      final Layer muteLayer, final Layer soloLayer) {
        this.parent = parent;
        cursorClip = parent.getCursorClip();
        MulticlipTarget multidrum = parent.multiclip();
        Track rack = multidrum == null ? driver.getViewControl().getCursorTrack()
                : driver.getViewControl().getCursorTrack().createMasterTrack(0);
        if (multidrum == null) {
            childLockPages = Map.of();
            childPadBank = null;
            childSends = null;
        } else {
            var instrument = parent.getEditTrack().createCursorDevice("FIRE_CHILD_INSTRUMENT",
                    "Fire child instrument", 2, CursorDeviceFollowMode.FIRST_INSTRUMENT);
            childLockPages = StepParameterLocks.createPages(instrument);
            childPadBank = instrument.createDrumPadBank(1);
            childPadBank.scrollPosition().markInterested();
            DrumPad childPad = childPadBank.getItemAt(0);
            childSends = new Send[]{childPad.sendBank().getItemAt(0), childPad.sendBank().getItemAt(1)};
            for (Send send : childSends) send.exists().markInterested();
        }
        rack.exists().markInterested();
        rack.name().markInterested();
        // Resolve the rack once: native repeat and Select audition share this endpoint.
        NoteRepeatInput repeatInput = new NoteRepeatInput(driver.getNoteInput(),
                () -> rack, driver.getDiagnosticLog()::log);
        padInput = new DrumPadNoteInput(driver.getNoteInput(), rack, multidrum != null, repeatInput, driver.getDiagnosticLog()::log);
        if (multidrum != null) {
            multidrum.onAuditionInvalidated(padInput::suspend);
            multidrum.observeInputNotes(repeatInput::observeNotes);
        }
        rack.exists().addValueObserver(exists -> {
            if (!exists) padInput.suspend();
            else if (parent.isActive() && (multidrum == null || multidrum.auditionReady())) padInput.rackReady();
        });
        driver.getHost().getPreferences().getSignalSetting("Test C1", "Diagnostics", "Trigger rack")
                .addSignalObserver(() -> {
                    Runnable release = padInput.testC1(parent.getAccentHandler().getCurrenVel());
                    if (release != null) {
                        driver.getHost().scheduleTask(release, 150);
                    } else {
                        driver.getHost().showPopupNotification("Fire: select the Drum Machine track");
                    }
                });
        driver.getHost().getPreferences().getSignalSetting("Test plain native C1", "Diagnostics", "Plain note")
                .addSignalObserver(() -> {
                    Runnable release = repeatInput.testC1(parent.getAccentHandler().getCurrenVel(), false, 0);
                    if (release != null) driver.getHost().scheduleTask(release, 1000);
                });
        driver.getHost().getPreferences().getSignalSetting("Test native octave 1", "Diagnostics", "Repeat octave 1")
                .addSignalObserver(() -> {
                    Runnable release = repeatInput.testC1(parent.getAccentHandler().getCurrenVel(), true, 1);
                    if (release != null) driver.getHost().scheduleTask(release, 1000);
                });
        driver.getHost().getPreferences().getSignalSetting("Test native repeat C1", "Diagnostics", "Native repeat")
                .addSignalObserver(() -> {
                    Runnable release = repeatInput.testC1(parent.getAccentHandler().getCurrenVel());
                    if (release != null) {
                        driver.getDiagnosticLog().log("NATIVE_REPEAT_TEST pitch=36");
                        driver.getHost().scheduleTask(release, 1000);
                    } else {
                        driver.getHost().showPopupNotification("Fire: rack unavailable; select group and press STOP");
                    }
                });
        final ViewCursorControl control = driver.getViewControl();

        padBank = control.getDrumPadBank();
        padBank.canScrollBackwards().markInterested();
        padBank.canScrollForwards().markInterested();
        padBank.scrollPosition().markInterested();

        setupPlaying(driver.getViewControl());

        displayTarget = new DisplayTarget(parent.getOled());

        final RgbButton[] rgbButtons = driver.getRgbButtons();
        for (int i = 0; i < 16; i++) {
            final RgbButton button = rgbButtons[i];
            final PadContainer pad = new PadContainer(this, i, control.getDrumPadBank().getItemAt(i), playing[i]);

            bindMain(button, mainLayer, pad);
            button.bind(muteLayer, () -> {
                pad.pad.mute().toggle();
                parent.notifyMuteAction();
            });
            button.bindLight(muteLayer, pad::mutingColors);
            button.bind(soloLayer, () -> {
                pad.pad.solo().toggle();
                parent.notifySoloAction();
            });
            button.bindLight(soloLayer, pad::soloingColors);
        }

        noteRepeatHandler = new NoteRepeatHandler(padInput.repeatInput(), parent);
        noteRepeatHandler.getNoteRepeatActive().addValueObserver(this::handleNoteRepeatChanged);

        initButtons(mainLayer, driver);
        padDisplayInfo = new DisplayInfo() //
                .addLine("Selected Pad", 1, 0, TextJustification.CENTER) //
                .addLine(this::getPadInfo, 2, 3, TextJustification.CENTER) //
                .create();
    }

    private void bindMain(final RgbButton button, final Layer mainLayer, final PadContainer pad) {
        pads.add(pad);
        button.bindPressed(mainLayer, p -> handlePadSelection(pad, p), pad::getColor);
    }

    private void initButtons(final Layer mainLayer, final AkaiFireDrumSeqExtension driver) {

        final BiColorButton browserNrButton = driver.getButton(NoteAssign.BROWSER);
        browserNrButton.bindPressed(mainLayer, noteRepeatHandler::handlePressed, noteRepeatHandler::getLightState);

    }

    private void handlePadSelection(final PadContainer pad, final boolean pressed) {
        if (!pressed) {
            padInput.pad(pad.index, false);
            padsHeld.remove(pad.index);
            return;
        }

        if (notePlayingEnabled()) {
            padInput.pad(pad.index, true);
        }
        if (parent.isSelectHeld()) return;

        if (parent.isCopyHeld()) {
            doNotesPadCopy(pad);
        } else if (parent.isShiftHeld()) {
            pad.pad.color().set(getPadColor(pad.pad));
        } else if (parent.isDeleteHeld()) {
            if (pad.index == selectedPadIndex && parent.clipReady()) {
                parent.clearNoteRow();
            } else {
                parent.registerPendingAction(new NoteAction(selectedPadIndex, pad.index, Type.CLEAR));
                selectPad(pad);
            }
        } else {
            parent.clearPendingAction();
            // Normal pad selection (only if Select is not held)
            selectPad(pad);
            padsHeld.add(pad.index);
        }
    }


    private void selectPad(PadContainer pad) {
        MulticlipTarget multidrum = parent.multiclip();
        if (multidrum == null) {
            pad.pad.selectInEditor();
        } else {
            parent.focusNote(MulticlipTarget.FIRST_NOTE + pad.index);
            multidrum.whenReady(this::executePendingPadAction);
        }
    }

    void syncMulticlipLane(int index) {
        if (index < 0 || index >= pads.size()) return;
        PadContainer pad = pads.get(index);
        selectedPad = pad;
        selectedPadIndex = index;
        currentPadColor = pad.displayColor();
        displayTarget.setFocusIndex(index);
        displayTarget.setName(getPadInfo());
        parent.setActiveRemoteControlsPage(pad.remotes());
        parent.getOled().showInfo(padDisplayInfo);
        pad.updateDisplay(displayTarget.getTypeIndex());
    }

    private Color getPadColor(DrumPad pad) {
        Color[] colors = {
            Color.fromHex("#d92e24"), // red
            Color.fromHex("#ff5706"), // orange
            Color.fromHex("#44c8ff"), // dark blue
            Color.fromHex("#0099d9"), // light blue
            Color.fromHex("#009d47"), // dark green
            Color.fromHex("#3ebb62"), // light green
            Color.fromHex("#d99d10"), // yellow
            Color.fromHex("#c9c9c9"), // white
            Color.fromHex("#5761c6"), // dark purple
            Color.fromHex("#bc76f0"), // light purple
        };
        Color currentColor = pad.color().get();

        int colorIndex = 0;
        for (int i = 0; i < colors.length; i++) {
            if (colors[i].toHex().equals(currentColor.toHex())) {
                colorIndex = i + 1;
            }
        }
        if (colorIndex == colors.length) {
            colorIndex = 0;
        }
        return colors[colorIndex];
    }

    void executeCopy(final List<NoteSnapshot> notes, final boolean copyParams) {
        parent.clearNoteRow();
        for (final NoteSnapshot noteStep : notes) {
            if (copyParams) parent.registerExpectedNoteChange(noteStep.x(), noteStep);
            parent.setLogicalStep(parent.noteChannel(), noteStep.x(),
                    (int) Math.round(noteStep.velocity() * 127), noteStep.duration(), noteStep.offset());
        }
    }

    void executeClear(final int origIndex) {
        parent.clearNoteRow();
        if (origIndex != -1) {
            selectPad(pads.get(origIndex));
        }
    }

    /**
     * The Pad has to be another pad then the currently selected pad. Copies notes
     * to that destination.
     *
     * @param pad destination pad of copy.
     */
    private void doNotesPadCopy(final PadContainer pad) {
        if (parent.noteEditsReady() && pad.index != selectedPadIndex) {
            final List<NoteStep> notes = parent.getOnNotes();
            parent.registerPendingAction(new NoteAction(selectedPadIndex, pad.index, Type.COPY_PAD,
                    notes.stream().map(parent::captureNote).toList()));
            if (parent.multiclip() == null) cursorClip.scrollToKey(drumScrollOffset + pad.index);
            selectPad(pad);
        }
    }

    public void executePadSelection(final PadContainer pad) {
        if (parent.isSelectHeld()) return;

        // Normal pad selection behavior
        currentPadColor = pad.getBitwigPadColor();
        selectedPad = pad;
        focusOnSelectedPad();
        selectedPadIndex = pad.getIndex();

        displayTarget.setFocusIndex(selectedPadIndex);
        displayTarget.setName(selectedPad.getName());

        parent.getOled().showInfo(padDisplayInfo);

        selectedPad.updateDisplay(displayTarget.getTypeIndex());
        executePendingPadAction();
    }

    private void executePendingPadAction() {
        final NoteAction pendingAction = parent.getPendingAction();
        if (pendingAction != null && pendingAction.getDestPadIndex() == selectedPadIndex) {
            parent.clearPendingAction();
            if (pendingAction.getType() == Type.CLEAR) {
                executeClear(pendingAction.getSrcPadIndex());
            } else if (pendingAction.getType() == Type.COPY_PAD) {
                boolean copyParams = !parent.isShiftHeld();
                if (cursorClip.exists().get()) executeCopy(pendingAction.getCopyNotes(), copyParams);
                else if (parent.multiclip() != null)
                    parent.multiclip().createClip(() -> executeCopy(pendingAction.getCopyNotes(), copyParams));
            }
        }
    }

    public void focusOnSelectedPad() {
        parent.resetEuclideanPattern();
        final int padIndex = selectedPad != null ? selectedPad.index : 0;
        parent.focusNote(drumScrollOffset + padIndex);
    }

    void focusChildSends(int note) {
        if (childPadBank != null) childPadBank.scrollPosition().set(note);
    }

    Parameter sendTarget(int slot) {
        if (childPadBank != null) {
            // Resolve the owning child's pad, never a mixer send on the parent rack.
            if (!parent.clipReady() || childPadBank.scrollPosition().get() != parent.multiclip().midiNote()) return null;
            Send send = childSends[slot];
            return send.exists().get() ? send : null;
        }
        return selectedPad == null ? null : selectedPad.sendTarget(slot);
    }

    CursorRemoteControlsPage lockControls(StepParameterLocks.Bank bank) {
        if (parent.multiclip() != null) {
            CursorRemoteControlsPage page = childLockPages.get(bank);
            return parent.clipReady() && StepParameterLocks.selectNamedPage(page, bank) ? page : null;
        }
        return selectedPad == null ? null : selectedPad.lockControls(bank);
    }

    Parameter[] lockTargets() {
        var banks = StepParameterLocks.Bank.values();
        int slotCount = StepParameterLocks.SLOTS_PER_PAGE;
        Parameter[] targets = new Parameter[banks.length * slotCount + 2];
        int index = 0;
        for (var bank : banks) {
            CursorRemoteControlsPage page = lockControls(bank);
            for (int slot = 0; slot < slotCount; slot++) targets[index++] = StepParameterLocks.target(page, slot);
        }
        targets[index] = sendTarget(0);
        targets[index + 1] = sendTarget(1);
        return targets;
    }

    int getSelectedNote() {
        if (selectedPad == null) return -1;
        return (parent.multiclip() == null ? drumScrollOffset : MulticlipTarget.FIRST_NOTE) + selectedPad.index;
    }

    public String getPadInfo() {
        if (parent.multiclip() != null) {
            Track child = parent.multiclip().childTrack(selectedPadIndex);
            if (child != null) return child.name().get();
        }
        if (selectedPad != null) {
            return selectedPad.getName();
        }
        return "";
    }

    public boolean isPadBeingHeld() {
        return !padsHeld.isEmpty();
    }

    public RgbLigthState getCurrentPadColor() {
        return parent.multiclip() != null && selectedPad != null ? selectedPad.displayColor() : currentPadColor;
    }

    private void setupPlaying(final ViewCursorControl control) {
        final DrumPadBank drumPadBank = control.getDrumPadBank();
        final CursorTrack cursorTrack = control.getCursorTrack();
        drumPadBank.scrollPosition().addValueObserver(offset -> {
            drumScrollOffset = offset;
            refreshActivity();
            if (parent.multiclip() == null) focusOnSelectedPad();
            applyScale();
        });
        for (int i = 0; i < 16; i++) {
            playing[i] = new BooleanValueObject();
            playing[i].set(false);
        }
        cursorTrack.playingNotes().addValueObserver(this::handleNotes);
        if (parent.multiclip() != null) parent.multiclip().observeActivity((lane, active) -> {
            activity.child(lane, active);
            refreshActivity();
        });
    }

    private void handleNotes(final PlayingNote[] notes) {
        activity.rack(notes);refreshActivity();
    }

    private void refreshActivity() {
        for(int i=0;i<16;i++)if(playing[i]!=null)playing[i].set(activity.playing(i,drumScrollOffset));
    }

    boolean notePlayingEnabled() {
        return parent.isSelectHeld() || noteRepeatHandler.getNoteRepeatActive().get();
    }

    private void handleNoteRepeatChanged(final boolean nrActive) {
        padInput.stopAll();
        if (nrActive) {
            noteRepeatHandler.activate();
            applyScale();
        } else {
            noteRepeatHandler.deactivate();
            if (!notePlayingEnabled()) {
                disableNotePlaying();
            }
        }
    }

    void disableNotePlaying() {
        padsHeld.clear();
        padInput.update(false, drumScrollOffset);
    }

    void applyScale() {
        padInput.repeatInput().audition(parent.isSelectHeld());
        padInput.update(parent.isActive() && notePlayingEnabled(), drumScrollOffset);
    }

    void activateNoteInput() {
        padInput.activate();
        applyScale();
    }

    void rackReady() {
        padInput.rackReady();
        applyScale();
    }

    void deactivateNoteInput() {
        disableNotePlaying();
        padInput.deactivate();
    }

    public void handleMainEncoder(final int inc) {
        noteRepeatHandler.handleMainEncoder(inc, parent.isAltHeld());
    }

    private BiColorLightState canScrollUp(final BiColorButton button) {
        if (padBank.scrollPosition().get() + (parent.isShiftHeld() ? 16 : 4) < 128) {
            if (button.isPressed()) {
                return BiColorLightState.FULL;
            }
            return BiColorLightState.HALF;
        }
        return BiColorLightState.OFF;
    }

    private BiColorLightState canScrollDown(final BiColorButton button) {
        if (padBank.scrollPosition().get() - (parent.isShiftHeld() ? 16 : 4) >= 0) {
            if (button.isPressed()) {
                return BiColorLightState.FULL;
            }
            return BiColorLightState.HALF;
        }
        return BiColorLightState.OFF;
    }

    void scrollForward(final boolean pressed) {
        if (!pressed) {
            return;
        }
        if (parent.isShiftHeld()) {
            padBank.scrollBy(4);
        } else {
            padBank.scrollBy(16);
        }
    }

    void scrollBackward(final boolean pressed) {
        if (!pressed) {
            return;
        }
        if (parent.isShiftHeld()) {

            padBank.scrollBy(-4);
        } else {
            padBank.scrollBy(-16);
        }
    }

    public DisplayTarget getDisplayTarget() {
        return displayTarget;
    }

    public void activateView(final int typeIndex, final String paramName) {
        // Try to fetch the real parameter name from the active remote controls page.
        CursorRemoteControlsPage remotePage = parent.getActiveRemoteControlsPage();
        String realParamName = paramName; // fallback value

        // For macro parameters, our typeIndex starts at 10.
        int offset = 10;
        int remoteParamIndex = typeIndex - offset;

        // Make sure the computed index is within the valid range.
        if (remotePage != null && remoteParamIndex >= 0 && remoteParamIndex < remotePage.getParameterCount()) {
            Parameter parameter = remotePage.getParameter(remoteParamIndex);
            if (parameter != null) {
                // Mark the parameter name as interested so we can read its current value.
                String assignedName = parameter.name().get();
                if (assignedName != null && !assignedName.isBlank()) {
                    realParamName = assignedName;
                }
            }
        }

        displayTarget.setTypeIndex(typeIndex, realParamName);
        displayTarget.activate();
        // Show the assignment even when there is no selected pad/value yet.
        parent.getOled().paramInfo(realParamName, parent.getPadInfo());
    }



    public void deactivateView() {
        displayTarget.deactivate();
    }

    public void modifyValue(final int typeIndex, final int inc) {
        if (selectedPad == null) {
            return;
        }
        selectedPad.modifyValue(typeIndex, inc, parent.isShiftHeld(), parent.isAltHeld());
    }

    public void bindPadParameters(final Layer layer) {
        for (final PadContainer pad : pads) {
            pad.bindParameters(layer);
        }
    }

    public void bindPadMacros(final Layer layer) {
        for (final PadContainer pad : pads) {
            pad.bindMacros(layer);
        }
    }

    public void bindPadMacrosShift(final Layer layer) {
        for (final PadContainer pad : pads) {
            pad.bindMacrosShift(layer);
        }
    }

    public void updateDisplay(final int index) {
        if (selectedPad != null) {
            selectedPad.updateDisplay(index);
        }

    }


    public NoteRepeatHandler getNoteRepeaterHandler() {
        return noteRepeatHandler;
    }

    private void handlePatternUpPressed(final boolean pressed) {
        if (pressed && parent.isAltHeld()) {
            scrollForward(true);
        }
    }

    private void handlePatternDownPressed(final boolean pressed) {
        if (pressed && parent.isAltHeld()) {
            scrollBackward(true);
        }
    }
}
