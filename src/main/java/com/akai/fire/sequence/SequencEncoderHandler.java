package com.akai.fire.sequence;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.akai.fire.AkaiFireDrumSeqExtension;
import com.akai.fire.NoteAssign;
import com.akai.fire.control.BiColorButton;
import com.akai.fire.control.TouchEncoder;
import com.akai.fire.display.OledDisplay;
import com.akai.fire.lights.BiColorLightState;
import com.akai.fire.utils.PatternButtons;
import com.bitwig.extension.controller.api.ControllerHost;
import com.bitwig.extension.controller.api.CursorRemoteControlsPage;
import com.bitwig.extension.controller.api.NoteOccurrence;
import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.Parameter;
import com.bitwig.extensions.framework.Layer;

public class SequencEncoderHandler extends Layer {

	private final static String[] user1ParamNames = { "Volume", "Panning", "Send 1", "Send 2" };
	private final static String[] user2ParamNames = { "Attack/Tune", "Decay/Decay", "Sust/Param1", "Decay/Param2" };
	private final static String[] user2ShiftParamNames = { "param5", "param6", "param7", "param8" };

	private final DrumSequenceMode parent;

	private EncoderMode encoderMode = EncoderMode.PAD_MIX;
	private Layer currentLayer;
	private final OledDisplay oled;
	private final Map<EncoderMode, Layer> modeMapping = new HashMap<>();
	private final Map<StepParameterLocks.Bank, Integer> lockOffsets = new EnumMap<>(StepParameterLocks.Bank.class);
	private final TouchEncoder[] encoders;
	private final CursorRemoteControlsPage trackRemotes;
	private final CursorRemoteControlsPage secondTrackRemotes;
	private final ControllerHost host;
	private long sendWrite;
	private int touchedTrackRemote = -1;

	private final PadHandler padHandler;

	@FunctionalInterface
	interface NoteDoubleGetter {
		double get(NoteStep step);
	}

	@FunctionalInterface
	interface NoteDoubleSetter {
		void set(NoteStep step, double value);
	}

	@FunctionalInterface
	interface NoteIntGetter {
		int get(NoteStep step);
	}

	@FunctionalInterface
	interface NoteIntSetter {
		void set(NoteStep step, int value);
	}

	public SequencEncoderHandler(final DrumSequenceMode drumMode, final AkaiFireDrumSeqExtension driver,
                                 final PadHandler padHandler) {
		super(driver.getLayers(), "Encoder_layer");
		this.parent = drumMode;
        this.oled = driver.getOled();
		this.padHandler = padHandler;
		host = driver.getHost();
		encoders = driver.getEncoders();
		trackRemotes = parent.getEditTrack().createCursorRemoteControlsPage(encoders.length);
		secondTrackRemotes = parent.getEditTrack().createCursorRemoteControlsPage("Fire Track Remotes 2", encoders.length, "");
		secondTrackRemotes.pageCount().markInterested();
		secondTrackRemotes.selectedPageIndex().markInterested();
		assign(EncoderMode.NOTE, new Layer(driver.getLayers(), "ENC_NOTE"), encoders);
		assign(EncoderMode.NOTE_EXTENDED, new Layer(driver.getLayers(), "ENC_NOTE_EXTENDED"), encoders);
		assign(EncoderMode.NOTE_REPEAT, new Layer(driver.getLayers(), "ENC_NOTE_REPEAT"), encoders);
		assignPadMix(new Layer(driver.getLayers(), "ENC_PAD_MIX"), encoders);
		assignPadRemotes(EncoderMode.PAD_REMOTES, new Layer(driver.getLayers(), "ENC_PAD_REMOTES"), encoders);
		assignPadRemotesShift(EncoderMode.PAD_REMOTES_SHIFT, new Layer(driver.getLayers(), "ENC_PAD_REMOTES_SHIFT"), encoders);
		assignParameterLocks(driver, EncoderMode.P_LOCKS, StepParameterLocks.Bank.MIXER);
		assignParameterLocks(driver, EncoderMode.P_LOCKS_SECOND, StepParameterLocks.Bank.USER_1);
		assignTrackRemotes(driver, EncoderMode.TRACK_REMOTES, trackRemotes);
		assignTrackRemotes(driver, EncoderMode.TRACK_REMOTES_SECOND, secondTrackRemotes);
		currentLayer = modeMapping.get(encoderMode);
		final BiColorButton modeButon = driver.getButton(NoteAssign.KNOB_MODE);
		modeButon.bindPressed(this, this::handleModeAdvance, this::modeToLight);

	}


	private void assign(final EncoderMode mode, final Layer layer, final TouchEncoder[] encoders) {
		modeMapping.put(mode, layer);
		final EncoderAccess[] assignments = mode.getAssignments();
		for (int i = 0; i < assignments.length; i++) {
			if (assignments[i] instanceof NoteStepAccess) {
				bindEncoder(layer, encoders[i], (NoteStepAccess) assignments[i]);
			}
		}
	}

	private void assignPadMix(final Layer layer, final TouchEncoder[] encoders) {
		modeMapping.put(EncoderMode.PAD_MIX, layer);
		for (int i = 0; i < encoders.length; i++) {
			bindPadEncoder(i, layer, encoders[i], user1ParamNames[i]);
		}
		padHandler.bindPadParameters(layer);
	}

	private void assignPadRemotes(final EncoderMode mode, final Layer layer, final TouchEncoder[] encoders) {
		modeMapping.put(mode, layer);
		for (int i = 0; i < encoders.length; i++) {
			int index = i;
			encoders[i].bindEncoder(layer, inc -> handleParam(index + 10, inc));

			encoders[i].bindTouched(layer, touched -> handleTouchParam(index + 10, touched, user2ParamNames[index]));
		}
		padHandler.bindPadMacros(layer);
	}

	private void assignPadRemotesShift(final EncoderMode mode, final Layer layer, final TouchEncoder[] encoders) {
		modeMapping.put(mode, layer);
		for (int i = 0; i < encoders.length; i++) {
			int index = i;
			encoders[i].bindEncoder(layer, inc -> handleParam(index + 14, inc));

			encoders[i].bindTouched(layer, touched -> handleTouchParam(index + 14, touched, user2ShiftParamNames[index]));
		}
		padHandler.bindPadMacrosShift(layer);
	}

	private void assignTrackRemotes(AkaiFireDrumSeqExtension driver, EncoderMode mode, CursorRemoteControlsPage page) {
		Layer layer = new Layer(driver.getLayers(), "ENC_" + mode.name());
		modeMapping.put(mode, layer);
		for (int i = 0; i < encoders.length; i++) {
			final int slot = i;
			Parameter parameter = page.getParameter(slot);
			parameter.exists().markInterested();
			parameter.name().markInterested();
			parameter.displayedValue().addValueObserver(value -> {
				if (encoderMode == mode && touchedTrackRemote == slot && trackRemoteReady(mode)) {
					showTrackRemote(slot, parameter);
				}
			});
			encoders[i].bindEncoder(layer, inc -> {
				if (!prepareTrackRemote(mode)) return;
				if (parameter.exists().get()) parameter.inc(inc / 100.0);
				showTrackRemote(slot, parameter);
			});
			encoders[i].bindTouched(layer, touched -> {
				if (touched) {
					touchedTrackRemote = slot;
					if (prepareTrackRemote(mode)) showTrackRemote(slot, parameter);
				} else if (touchedTrackRemote == slot) {
					touchedTrackRemote = -1;
					oled.clearScreenDelayed();
				}
			});
		}
	}

	private boolean trackRemoteReady(EncoderMode mode) {
		return mode != EncoderMode.TRACK_REMOTES_SECOND || (secondTrackRemotes.pageCount().get() >= 2
				&& secondTrackRemotes.selectedPageIndex().get() == 1);
	}

	private boolean prepareTrackRemote(EncoderMode mode) {
		if (trackRemoteReady(mode)) return true;
		if (secondTrackRemotes.pageCount().get() >= 2) {
			secondTrackRemotes.selectedPageIndex().set(1);
			oled.paramInfo("Track Remotes 2", "Opening page 2");
		} else {
			oled.paramInfo("Track Remotes 2", "Add page 2 in Bitwig");
		}
		return false;
	}

	private void showTrackRemote(int slot, Parameter parameter) {
		if (parameter.exists().get()) {
			oled.paramInfo(parameter.name().get(), parameter.displayedValue().get(), "Track Remote " + (slot + 1));
		} else {
			oled.paramInfo("Track Remote " + (slot + 1), "Map this slot in Bitwig");
		}
	}

	private void assignParameterLocks(AkaiFireDrumSeqExtension driver, EncoderMode mode, StepParameterLocks.Bank bank) {
		Layer layer = new Layer(driver.getLayers(), "ENC_" + mode.name());
		modeMapping.put(mode, layer);
		for (int i = 0; i < encoders.length; i++) {
			final int knob = i;
			encoders[i].bindEncoder(layer, inc -> editLock(bank, knob, inc));
			encoders[i].bindTouched(layer, touched -> {
				if (touched) showLock(bank, knob, parent.getHeldNotes());
				else oled.clearScreenDelayed();
			});
		}
	}

	void browseLockSlots(int direction) {
		StepParameterLocks.Bank bank = encoderMode.lockBank();
		if (bank == null) return;
		lockOffsets.put(bank, direction < 0 ? 0 : StepParameterLocks.KNOBS_PER_BANK);
		showMode();
		oled.clearScreenDelayed();
	}

	private int lockSlot(StepParameterLocks.Bank bank, int knob) {
		return lockOffsets.getOrDefault(bank, 0) + knob;
	}

	private void editLock(StepParameterLocks.Bank bank, int knob, int inc) {
		List<NoteStep> notes = parent.getHeldNotes();
		Parameter target = StepParameterLocks.target(padHandler.lockControls(bank), lockSlot(bank, knob));
		if (notes.isEmpty() || target == null) {
			showLock(bank, knob, notes);
			return;
		}
		boolean reset = parent.getDeleteHeld().get();
		parent.registerModifiedSteps(notes);
		double firstValue = StepParameterLocks.adjust(notes.get(0), target, inc, reset);
		for (NoteStep note : notes.subList(1, notes.size())) {
			StepParameterLocks.adjust(note, target, inc, reset);
		}
		showLockValue(target, notes, firstValue);
	}

	private void showLock(StepParameterLocks.Bank bank, int knob, List<NoteStep> notes) {
		int slot = lockSlot(bank, knob);
		Parameter target = StepParameterLocks.target(padHandler.lockControls(bank), slot);
		if (target == null) {
			oled.paramInfo(bank.pageName, "Map slot " + (slot + 1));
		} else if (notes.isEmpty()) {
			oled.paramInfo(target.name().get(), "Hold a step");
		} else {
			showLockValue(target, notes, notes.get(0).modulation(target));
		}
	}

	private void showLockValue(Parameter target, List<NoteStep> notes, double value) {
		String formatted = String.format(Locale.ROOT, "%+.0f%%", value * 100);
		oled.paramInfo(target.name().get(), formatted, parent.getDetails(notes));
	}

	public void toggleShiftForCurrentMode() {
		EncoderMode alternate = encoderMode.nextAlternate();
		if (alternate != encoderMode) switchMode(alternate);
	}

	private void bindEncoder(final Layer layer, final TouchEncoder encoder, final NoteStepAccess access) {
		encoder.bindEncoder(layer, inc -> handleMod(inc, access));
		encoder.bindTouched(layer, touched -> handleTouch(touched, access));
	}

	private void bindPadEncoder(final int index, final Layer layer, final TouchEncoder encoder,
			final String parameterName) {
		encoder.bindEncoder(layer, inc -> {
			if (index >= 2 && parent.hasHeldSteps()) editSendLock(index - 2, inc);
			else handleParam(index, inc);
		});
		encoder.bindTouched(layer, touched -> {
			if (touched && index >= 2 && parent.hasHeldSteps()) {
				showSendLock(index - 2, padHandler.sendTarget(index - 2), parent.getHeldNotes());
			} else {
				handleTouchParam(index, touched, parameterName);
			}
		});
	}

	private void editSendLock(int slot, int increment) {
		padHandler.deactivateView();
		List<NoteStep> notes = parent.getHeldNotes();
		Parameter send = padHandler.sendTarget(slot);
		if (send == null || notes.isEmpty()) {
			showSendLock(slot, send, notes);
			return;
		}
		parent.registerModifiedSteps(notes);
		boolean reset = parent.getDeleteHeld().get();
		NoteStep first = notes.get(0);
		int step = first.x();
		int channel = first.channel();
		double expected = StepParameterLocks.adjust(first, send, increment, reset);
		for (NoteStep note : notes.subList(1, notes.size())) {
			StepParameterLocks.adjust(note, send, increment, reset);
		}
		long ticket = ++sendWrite;
		host.scheduleTask(() -> {
			if (ticket != sendWrite || encoderMode != EncoderMode.PAD_MIX || send != padHandler.sendTarget(slot)
					|| !parent.hasHeldSteps()) return;
			List<NoteStep> held = parent.getHeldNotes();
			if (held.isEmpty() || held.get(0).x() != step || held.get(0).channel() != channel) return;
			if (Math.abs(held.get(0).modulation(send) - expected) > .005) {
				oled.paramInfo("FX " + (slot + 1) + " Lock", "No send readback");
			} else {
				showSendLock(slot, send, held);
			}
		}, 150);
	}

	private void showSendLock(int slot, Parameter send, List<NoteStep> notes) {
		String label = "FX " + (slot + 1) + " Lock";
		if (send == null) {
			oled.paramInfo(label, parent.multiclip() == null ? "Add an FX return" : "Needs child pad FX");
		} else if (notes.isEmpty()) {
			oled.paramInfo(label, "Hold a note");
		} else {
			String amount = String.format(Locale.ROOT, "%+.0f%%", notes.get(0).modulation(send) * 100);
			oled.paramInfo(label, amount, parent.getDetails(notes));
		}
	}

	private void handleTouchParam(final int index, final Boolean touched, final String parameterName) {
		if (touched) {
			padHandler.activateView(index, parameterName);
			padHandler.updateDisplay(index);
		} else {
			padHandler.deactivateView();
		}
	}

	private void handleParam(final int index, final int inc) {
		padHandler.modifyValue(index, inc);
	}

	private void handleModeAdvance(final boolean pressed) {
		if (!pressed) {
			oled.clearScreenDelayed();
			return;
		}
		if (parent.isSelectHeld()) {
			showMode();
		} else if (parent.isShiftHeld()) {
			toggleShiftForCurrentMode();
		} else {
			switchMode(encoderMode.nextPrimary());
		}
	}

	private void showMode() {
		StepParameterLocks.Bank bank = encoderMode.lockBank();
		if (bank != null) {
			CursorRemoteControlsPage page = padHandler.lockControls(bank);
			StringBuilder labels = new StringBuilder();
			int first = lockSlot(bank, 0);
			for (int slot = first; slot < first + StepParameterLocks.KNOBS_PER_BANK; slot++) {
				Parameter target = StepParameterLocks.target(page, slot);
				if (slot > first) labels.append("\n");
				labels.append(slot + 1).append(": ")
						.append(target == null ? "Lock " + (slot + 1) : target.name().get());
			}
			oled.detailInfo(bank.pageName + " " + (first + 1) + "-" + (first + StepParameterLocks.KNOBS_PER_BANK), labels.toString());
		} else if (encoderMode == EncoderMode.TRACK_REMOTES) {
			oled.detailInfo("Track Remotes", encoderMode.getDynamicInfo(trackRemotes));
		} else if (encoderMode == EncoderMode.TRACK_REMOTES_SECOND) {
			if (prepareTrackRemote(encoderMode)) oled.detailInfo("Track Remotes 2", encoderMode.getDynamicInfo(secondTrackRemotes));
		} else if (encoderMode == EncoderMode.PAD_REMOTES || encoderMode == EncoderMode.PAD_REMOTES_SHIFT) {
			CursorRemoteControlsPage page = parent.getActiveRemoteControlsPage();
			oled.detailInfo("Encoder Mode", encoderMode.getDynamicInfo(page));
		} else {
			oled.detailInfo("Encoder Mode", encoderMode.getInfo());
		}
	}


	private void switchMode(final EncoderMode newMode) {
		sendWrite++;
		touchedTrackRemote = -1;
		padHandler.deactivateView();
		encoderMode = newMode;
		currentLayer.deactivate();
		currentLayer = modeMapping.get(encoderMode);
		currentLayer.activate();
		applyResolution(encoderMode);

		showMode();
		oled.clearScreenDelayed();
	}


	private void applyResolution(final EncoderMode mode) {
		final EncoderAccess[] assignments = mode.getAssignments();
		for (int i = 0; i < assignments.length; i++) {
			encoders[i].setStepSize(assignments[i].getResolution());
		}
		if (assignments.length == 0) {
			for (int i = 0; i < encoders.length; i++) {
				encoders[i].setStepSize(0.25);
			}
		}
	}

	private BiColorLightState modeToLight() {
		return encoderMode.getState();
	}

	private void handleMod(final int inc, final NoteStepAccess accessor) {
		final List<NoteStep> notes = parent.isPadBeingHeld() ? parent.getOnNotes() : parent.getHeldNotes();
		if (notes.isEmpty()) {
			return;
		}
		for (int i = 0; i < notes.size(); i++) {
			final NoteStep note = notes.get(i);

			final String function = parent.isPadBeingHeld() ? "ALL " + accessor.getName() : accessor.getName();
			final String details = parent.getDetails(notes);
			final boolean first = i == 0;

			if (accessor.getUnit() == NoteValueUnit.MIDI || accessor.getUnit() == NoteValueUnit.NONE) {
				final Integer newValue = accessor.applyIntIncrement(inc, note);
				if (first && newValue != null) {
					oled.paramInfo(function, newValue, details, accessor.getMinInt(), accessor.getMaxInt());
				}
			} else if (accessor.getUnit() == NoteValueUnit.OCCURENCE) {
				final NoteOccurrence newValue = incrementOccurence(inc, note);
				if (newValue != null) {
					oled.paramInfo(function, newValue.toString().replace("_", " "), details);
				}
			} else if (accessor.getUnit() == NoteValueUnit.RECURRENCE) {
				final Integer newValue = accessor.applyIntIncrement(inc, note);
				if (first && newValue != null) {
					parent.updateRecurrencLength(newValue);
					oled.paramInfo(function, newValue, details, accessor.getMinInt(), accessor.getMaxInt(), 1);
				}
			} else {
				handleIncDouble(inc, accessor, notes, note, first);
			}
		}
	}

	private NoteOccurrence incrementOccurence(final int inc, final NoteStep note) {
		final NoteOccurrence occurrence = note.occurrence();
		final NoteOccurrence[] vs = NoteOccurrence.values();
		int index = -1;
		for (int en = 0; en < vs.length; en++) {
			if (occurrence == vs[en]) {
				index = en;
				break;
			}
		}
		final int next = index + inc;
		if (next >= 0 && next < vs.length) {
			final NoteOccurrence newValue = vs[next];
			note.setOccurrence(newValue);
			return newValue;
		}
		return null;
	}

	private void handleIncDouble(final int inc, final NoteStepAccess accessor, final List<NoteStep> notes,
			final NoteStep note, final boolean print) {
		Double newValue = null;
		if (accessor.getUnit() == NoteValueUnit.NOTE_LEN) {
			final double stepLen = note.duration() / parent.getGridResolution();

			final double newStepLen = incrementStepLength(inc, stepLen, 0.1, 16.0);
			if (newStepLen != stepLen) {
				newValue = newStepLen * parent.getGridResolution();
				note.setDuration(newValue);
			}
		} else {
			newValue = accessor.applyDoubleIncrement(inc, note);
		}

		if (print && newValue != null) {
			final String details = parent.getDetails(notes);
			showDoubleValue(accessor, newValue, details);
		}
	}

	private double incrementStepLength(final int inc, final double stepLen, final double min, final double max) {
		double newStepLength = 0;
		if (stepLen <= 1.0) {
			newStepLength = incStep(inc, stepLen, 0.01);
		} else if (stepLen <= 2.0) {
			newStepLength = incStep(inc, stepLen, 0.02);
		} else if (stepLen <= 4.0) {
			newStepLength = incStep(inc, stepLen, 0.05);
		} else {
			newStepLength = incStep(inc, stepLen, 0.1);
		}
		if (newStepLength < min) {
			return min;
		} else if (newStepLength > max) {
			return max;
		}

		return newStepLength;
	}

	private double incStep(final int inc, final double stepLen, final double amount) {
		double newStepLength;
		newStepLength = stepLen + amount * inc;
		// TODO figure out snapping
//		final double roundValue = Math.round(newStepLength);
//		final double diff = Math.abs(newStepLength - roundValue);
//		if (diff < amount) {
//			return roundValue;
//		}
		return newStepLength;
	}

	private void showDoubleValue(final NoteStepAccess accessor, final Double value, final String details) {
		if (accessor.getUnit() == NoteValueUnit.SEMI) {
			oled.paramInfoDouble(accessor.getName(), value, details, accessor.getMin(), accessor.getMax());
		} else if (accessor.getUnit() == NoteValueUnit.NOTE_LEN) {
			oled.paramInfoDuration(accessor.getName(), value, details, parent.getGridResolution());
		} else {
			oled.paramInfoPercent(accessor.getName(), value, details, accessor.getMin(), accessor.getMax());
		}
	}

	private void handleTouch(final boolean touched, final NoteStepAccess accessor) {
		if (!touched) {
			oled.clearScreenDelayed();
			if (accessor.getUnit() == NoteValueUnit.RECURRENCE) {
				parent.exitRecurrenceEdit();
			} else if (accessor.getUnit() == NoteValueUnit.NOTE_LEN) {
				parent.getLengthDisplay().set(false);
			}
			return;
		}
		final List<NoteStep> heldNotes = parent.getHeldNotes();
		if (parent.getDeleteHeld().get() && accessor.canReset()) {
			accessor.applyReset(parent.getOnNotes());
			oled.paramInfo("Reset:" + accessor.getName(), parent.getPadInfo());
		} else if (heldNotes.isEmpty()) {
			oled.paramInfo(accessor.getName(), parent.getPadInfo());
		} else {
			final NoteStep note = heldNotes.get(0);
			final String details = parent.getDetails(heldNotes);
			if (accessor.getUnit() == NoteValueUnit.NOTE_LEN) {
				parent.getLengthDisplay().set(true);
			}

			if (accessor.getUnit() == NoteValueUnit.MIDI || accessor.getUnit() == NoteValueUnit.NONE) {
				final int value = accessor.getInt(note);
				oled.paramInfo(accessor.getName(), value, details, accessor.getMinInt(), accessor.getMaxInt());
			} else if (accessor.getUnit() == NoteValueUnit.OCCURENCE) {
				oled.paramInfo(accessor.getName(), note.occurrence().toString().replace("_", " "), details);
			} else if (accessor.getUnit() == NoteValueUnit.RECURRENCE) {
				final int value = accessor.getInt(note);
				oled.paramInfo(accessor.getName(), value, details, accessor.getMinInt(), accessor.getMaxInt());
				parent.enterRecurrenceEdit(heldNotes);
			} else {
				final double value = accessor.getDouble(note);
				showDoubleValue(accessor, value, details);
			}
			parent.registerModifiedSteps(heldNotes);
		}
	}

	@Override
	protected void onActivate() {
		currentLayer.activate();
		applyResolution(encoderMode);
	}

	@Override
	protected void onDeactivate() {
		sendWrite++;
		touchedTrackRemote = -1;
		padHandler.deactivateView();
		currentLayer.deactivate();
	}

}
