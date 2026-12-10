# Akai Fire Nudger

A Bitwig Studio drum-sequencer extension for the Akai Fire, based on Eric Ahrens' controller code, with additional work by R. Hawtin and this fork. This README describes the additions and changed controls in this version; [CHANGES.md](CHANGES.md) contains the development history.

Current build: **`0.88-bitwig-6.2-multidrum-1`**. Requires **Bitwig Studio 6.2 Beta 1 or later** (Controller API 26). Multidrum uses one launcher MIDI clip per drum, so each child track can loop independently.

## Differences from Eric's original

| Area | Added or changed in this fork |
| --- | --- |
| Euclidean sequencing | Adjustable pulses and rotation, protection for manual notes, and generated-note ownership retained through fine nudges. |
| Microtiming | Selected-pitch, MIDI-channel-aware nudging; held-note scope; ±40% step limits and movement feedback. |
| Step display and editing | Bitwig’s native grid keeps early and late notes on the same pad for step edits. |
| Groove Shapes / velocity | Logic 16A–E timing presets across the selected drum clip, using native note offsets. Optional signed velocity shaping lives in Settings; Groove Lock retains both layers after note edits. |
| Mute/solo | Persistent modes, optional dedicated second row, and state lights/colours. |
| Encoders | Per-note pitch, additional repeat controls, User 2 remote controls with an alternate bank, and parameter-name feedback. |
| Other controls | Track pinning, clip-content duplication when doubling length, colour cycling, undo/redo, record quantization, Fill, and launcher automation write. |
| Installation and diagnostics | Atomic archive replacement, runtime build identification in settings/console, and a diagnostic log. |

## Quick control reference

“Select” means the large Select encoder. “Bank arrows” means the left/right Bank buttons.

| Gesture | Function |
| --- | --- |
| Shift + turn Select | Increase/decrease Euclidean pulses on the selected drum's current page. |
| Shift + Alt + turn Select | Rotate the Euclidean pattern. |
| Hold step pad(s) + Bank left/right | Nudge those notes earlier/later. |
| Bank left/right alone in Mixer or User 1 modulation mode | Select remote slots 1–4 or 5–8. |
| Alt + turn Select, in group mode | Set the selected child clip’s loop length in steps. |
| Pattern Up/Down, in group mode | Browse the selected child clip’s step pages. |
| Alt + Bank left/right | Rotate the selected drum’s visible step page by one grid step. |
| Shift + Bank left/right | Undo/redo. |
| Hold first left button (Select) + top-row pad | Audition the drum without changing the editing lane. |
| BROWSER | Toggle note repeat; hold a top-row pad to repeat it. |
| Short tap on a step | Add/delete a note. |
| Hold an existing step for at least 250 ms | Preserve the note on release, even without an edit. |
| STEP tap | Toggle Accent. |
| Hold STEP + press Select | Switch between Groove and Amount. |
| Hold STEP + turn Select | Adjust the displayed groove field. |
| NOTE | Toggle record quantization between Off and 1/16. |
| DRUM | Toggle Bitwig Fill mode. |
| Metronome | Select the playing child scene in group mode. Shift + Metronome toggles launcher automation write. |
| STOP | Acquire the configured group, or toggle track pinning in single-track mode. |
| Shift + drum pad / clip pad | Cycle its colour through the predefined palette. |
| Shift + double clip length using Last Step | Duplicate the clip content as its length doubles. |
| Shift + knob-mode button | Toggle the current encoder mode's alternate bank, where available. |

Select + top-row pad auditions immediately by forwarding the original hardware MIDI through the explicitly routed native note input. While Select is held, the arpeggiator is disabled even when BROWSER is on. Releasing Select first releases any held audition notes.

BROWSER repeat uses Bitwig's native arpeggiator and transport clock, with one octave (the original held pitches), straight/triplet rates, fixed Normal/Accent velocity and 50% gate. Shuffle, humanize and pressure-derived velocity are disabled. Release a pad or toggle BROWSER off to stop. Assign Fire's MIDI input and output ports in Bitwig's controller settings and enable its native MIDI input. The extension routes it to the shared group Drum Machine in multidrum mode, or to the selected track in single-track mode, and excludes it from All Inputs. Repeat hits never use controller timers.

The first pad row selects drums; the last two rows provide a 32-step sequencer page. Under **Functionalities → Second Row**, choose `Mute-Row` or `ClipLaunch-Row`, then restart the extension/host to apply the layout.

## Euclidean pulses and rotation

Hold **Shift** and turn **Select** to add or remove pulses across the current page, using its current grid resolution and up to 32 active steps. The display shows the pulse count and page length. Releasing Shift retains the active pulse count.

Notes present before generation are protected. Reducing pulses to zero removes only generated notes. Explicitly adding or copying a step makes it manual/protected; deleting a step also preserves the running pulse count.

**Fine nudging preserves ownership:** generated notes remain generated after held-step nudging. Lowering pulses removes them at their actual shifted positions. Manual notes stay protected, even if nudged at the same time.

Hold **Shift + Alt** and turn **Select** to rotate generated hits without moving manual notes. Rotation can be set before adding pulses and wraps at the active page length. For example, four pulses with rotation +2 in 16 steps produces hits at steps 3, 7, 11 and 15.

Rotation for drum notes **36–52** is saved in the project's document settings. Save a template to reuse starting rotations. Racks using the same note positions share those rotation settings within a project.

Pulse count and generated/manual ownership are temporary. Changing pad, clip, page or grid starts a fresh overlay; page rotation, undo/redo and extension reload also reset it. Existing notes then become protected. Ownership lost in an earlier session is not reconstructed from the MIDI notes.

## Fine nudging and fixed pad positions

Each Bank-arrow press moves a note **1/64 beat**, not 1/64 of a whole note. Left is earlier; right is later. Hold steps to target them. Other pitches are not shifted. MIDI channels and note properties are retained.

Movement is bounded to **±40% of the current grid step**, rounded down to the available fine increments. At the default 1/16-note grid, that is **six presses each way (37.5%)**. Releasing and re-holding does not reset the limit. Existing notes outside the range can move back toward their nearest slot, but not farther away.

Bitwig stores timing as a signed offset relative to the nearest grid step. A note nudged early or late keeps its pad, so you can select, edit, copy or delete it from that pad. The OLED shows the movement during the current hold, such as `-3/64 beat` or `+2/64 beat`. Mixed movement can display a range, and reaching the cap displays `40% step limit`. Nudges execute on arrow press, so either button can be released first.

Timing edits use grid-aligned loops of up to **64 beats**. At the first step, an early nudge writes a negative native offset. Playback of that onset at the loop boundary is handled by Bitwig.

## Set up multidrum

1. Put a **Drum Machine** on the group’s master chain. Add a direct instrument child track for each drum and route its **note output** to the group’s Drum Machine if it shares that rack.
2. Place the child launcher clips in the same scene. From the first child onward, the top row edits MIDI notes **36–51**. New notes use MIDI channels **1–16** respectively, as in the original setup.
3. In the Fire controller settings, use **Sequencer → Clip source → Group child tracks**. **Hard pin group track** chooses the group by track number. Set it to **0** to acquire the selected group instead, then press **STOP**.
4. Launch a scene and press **Metronome** to bring its clips under Fire editing. The optional **ClipLaunch-Row** layout lets you select or launch child slots. **Alt + clip pad** launches the scene across the children and creates empty clips in missing slots.

Choose a drum on the top row. A step press in an empty slot creates a four-beat clip. Hold **Alt** and turn **Select** to change the selected clip’s loop length by one grid step per increment, up to 64 beats. Set hats to 12 steps and kick to 16, then launch their clips together. Both retain their own loop lengths. **Pattern Up/Down** browses the selected lane’s step pages. **Alt + Select** is reserved for loop length in group mode. **Shift + Alt + Select** still rotates Euclidean hits.

Choose **Selected track** under **Clip source** and reload the extension to use a single Drum Machine clip. The dedicated `6.2` branch is also available for that setup.

## Groove Shapes and accent

Hold **STEP** to open the groove page. It has just two controls:

- **Groove:** turn Select to choose the preset.
- **Amount:** press Select to switch to Amount, then turn it from 0–100%.

Press Select to switch back. Changes apply across the child clips in the captured scene, or across the selected drum clip in single-track mode. A short STEP tap still toggles Accent, and Shift + Select retains its Euclidean function.

The default preset is **Logic 16C (58%)**. The first nonzero Amount captures the clip's original timing and velocity. Later changes use those originals, and **Amount 0% restores both**. Reopening the page or choosing another drum pad keeps the session. Selecting another scene, changing the grid, or resizing a child loop starts a new baseline. A loop resize keeps the timing already written to the clips.

Groove can edit during playback. Recording clips are protected, and each write is checked against the clip's readback. The Fire shows the groove name and percentage, with `>` marking the active control. Errors appear as Bitwig notifications.

**Settings → Sequencer → Groove lock** defaults to **On**. Added notes inherit the current groove and velocity shaping, and deleted notes stay deleted. This applies to Fire edits, Euclidean fills and edits in Bitwig. Existing notes keep their original baselines. Groove Lock checks for edits every 500 ms when idle, and Fire edits wait 150 ms to settle. Turning Lock off disables automatic reconciliation.

Presets: **Logic 16A (straight), 16B (54%), 16C (58%), 16D (62%), 16E (66%)**.
These are timing templates on a sixteenth-note base, resetting at the clip's loop. Amount scales the displacement; the percentage in the preset name is its
full swing ratio. 16F is deliberately omitted to retain our 40% pad limit.
The previous mathematical/motion shapes remain internal for regression coverage
but are no longer in the controller's preset selector.

Timing changes use Bitwig's in-place note offsets with the same 1/64-beat increments and 40% step limit as manual nudging. Tiny amount changes can round to zero. Full B/C/D/E delays round to 1/3/4/5 increments respectively.

**Settings → Groove velocity** contains the optional velocity layer:

| Setting | Default / behavior |
| --- | --- |
| Enable | Off. Turning Off restores original velocities while retaining timing and the velocity settings. |
| Amount | 0%, range −100% to +100%. Zero restores exact original velocities; positive amounts blend toward the strong/weak pattern; negative amounts reverse it. |
| Min / Max | 70 / 120, each 1–127. Moving one past the other moves its counterpart too. |
| Phase | 0 or 1; swaps strong/weak positions independently of timing. |
| Reset | Sets velocity Amount and Phase to zero without changing timing. |

At display Amount 100% and velocity Amount +100%, sixteenth positions alternate
Max/Min; velocity −100% gives Min/Max. The display percentage scales both layers: for
example, display 50% with velocity +80% gives an effective velocity blend of +40%.
Returning the display to 0% restores both originals without changing saved settings.
The original grid position chooses the accent, so missing notes never shift the
pattern. At an effective velocity amount of +50%, an original velocity of 100
aimed at 70 becomes 85.
This is our optional velocity profile, **not an original Logic velocity curve**
or exact Ableton emulation. For velocity without timing swing, choose Logic 16A
and raise the display Amount.
Velocity uses the same clip and Groove Lock as timing. Adjust Groove or Amount once to establish a baseline. Subsequent velocity preference edits apply to that session, and loading preferences never edits clips. Groove addresses onsets by pitch, MIDI channel and grid step. Unsafe overlaps and loop-boundary moves are rejected.

The original **Agogo/Timbales/Congas/Bongo velocity groove** and its integration
are archived in [archive/t1-velocity-groove](archive/t1-velocity-groove/README.md),
excluded from the build. New notes no longer inherit those contours. Normal and
Euclidean-created notes start with the current Normal/Accent velocity. Groove Lock
then applies the optional velocity layer from that original value. Surviving notes
retain their original velocity baseline; independently edited velocities become
new per-note baselines during lock reconciliation.
Accent velocities remain independent **General velocity** settings (1–127;
defaults 100 and 127), including note-repeat input velocity.

## Mute, solo and encoder changes

Mute and solo modes can remain active until another mode is chosen. The dedicated second-row layout supports mute and solo without replacing the step-edit rows, with red/green state feedback. Clip colours are retained in the corresponding clip-row modes.

Encoder mode assignments in this fork:

| Mode | Encoders 1–4 |
| --- | --- |
| Channel | Pad Level, Pan, FX 1, FX 2 |
| Mixer | Modulation 1, slots 1–8 of the pad device’s `firelock1` page |
| Mixer alternates | Track Remotes, Pad Remotes 1–4, Pad Remotes 5–8 |
| User 1 | Modulation 2, slots 1–8 of the pad device’s `firelock2` page |
| User 1 alternate | Track Remotes page 2, slots 1–4 |
| User 2 | Velocity, Chance, Repeats, Pitch |
| User 2 alternates | Velocity Spread, Pressure, Length, Occurrence, then repeat curve controls |

Press **KNOB MODE** to cycle the four lights. Press **Shift + KNOB MODE** to cycle a light's alternates. In multidrum mode, Pattern Up/Down is for step pages.

### Per-step FX sends

With **Channel** lit, select the drum, hold a step pad and turn **knob 3 (FX 1)** or **knob 4 (FX 2)**. Turning without step pads held adjusts the drum pad's live send. Hold the step and **DELETE** while turning to clear its send lock.

For a reverb throw, put reverb on FX 1, keep the snare pad's base send down, then raise its FX 1 lock on a single hit. The Fire reads back the note's modulation amount from Bitwig. In multidrum mode, send locks target the assigned pad of a Drum Machine on the child track. Shared rack sends remain live controls, and a child note can’t address them directly. If the beta returns no change, the OLED shows **No send readback** while the step remains held.

### Per-step parameter locks

In multidrum mode, add two remote pages on the child track’s first instrument. In single-track mode, add them on the drum pad’s first device. Name them `firelock1` and `firelock2` and map up to eight parameters on each. The Fire selects them by page name in any order.

Bitwig’s Event Modulation targets belong to the same track as the clip. Put the controlled instrument or effect on the child when you want its per-note locks. **Mixer** uses `firelock1`. **User 1** uses `firelock2`. With no steps held, press **Bank Left** for slots 1–4 or **Bank Right** for slots 5–8. The OLED shows the active four slots. Hold a step while turning a knob to edit that note’s modulation. Hold **DELETE** with the step and turn the knob to clear the lock. **User 2**, knob 4 adjusts per-note Pitch in semitones.

### Track Remotes

Open the Track Remotes of the Drum Machine track in single-track mode, or of the selected child in multidrum mode. Use the mapping buttons in slots 1–4 to select device parameters. A Filter+ after Drum Machine provides a cutoff for the whole rack. To reach one drum instead, map the cutoff of the filter on that drum's chain.

On the Fire, go to **Mixer**, then press **Shift + KNOB MODE** once to enter **Track Remotes**. The four encoders control the first four slots on the track's selected remote page. **User 1 → Shift + KNOB MODE** accesses the first four slots of the track's second remote page. Add a second page in Bitwig if you only have one. Their edits change the mapped device's base settings. For a cutoff change on individual hits, use one of the pad device’s named modulation pages and the held-step gesture.

## What is saved?

| State | Storage |
| --- | --- |
| MIDI notes, nudged timing, velocities and note properties | Bitwig clips, saved with the project |
| Per-note Euclidean rotation (36–52) | Bitwig project document settings |
| Layout and normal/accent preferences | Bitwig controller preferences |
| Euclidean pulse count and generated-note ownership | Extension memory for the current editing context |
| Groove velocity controls | Controller preferences (initial load does not edit clips) |
| Groove shape/amount and baseline snapshots | Extension memory for the current editing context |

## Build, install and verify

Use Java 17, Maven and Python 3. With Maven dependencies already cached:

```sh
./scripts/check-sequencer.sh
python3 scripts/install-extension.py
```

For a first build, run `mvn package` with dependency access before the offline check script. The script runs 26 regression suites against the packaged JAR and creates `target/FireNudger.bwextension`.

The installer defaults to `~/Documents/Bitwig Studio/Extensions/FireNudger.bwextension`. An optional destination supports other locations:

```sh
python3 scripts/install-extension.py "/path/to/Bitwig Studio/Extensions/FireNudger.bwextension"
```

It validates the archive and replaces it atomically. **Save the project and fully quit/reopen Bitwig after installing.** Restarting only the controller can retain cached code. Avoid overwriting a loaded archive with a direct copy; this previously caused class-loading errors. `mvn install` no longer deploys into Bitwig's Extensions folder.

In the Fire controller settings, **About → Loaded build** shows the running version. Clicking it prints the version to Bitwig's controller console; the console also prints it at initialization. The current expected build is `0.88-bitwig-6.2-multidrum-1`.

`FireNudger.log` in the Bitwig Extensions folder records startup, native audition and Groove diagnostics. Automated checks cover Groove Shapes fixtures and session safety, Euclidean ownership, delayed observations, collisions, loop/page seams, channel isolation and copy snapshots. On the Fire, verify held-step nudges and Alt + Bank page rotation during playback, especially the first step at the loop boundary, and return Groove Amount to 0% after applying it to 12-step and 16-step children in the same scene. **Diagnostics → Test C1 → Trigger rack** plays a short C1 directly on the resolved rack track, independently of the Fire pad gestures. **Diagnostics → Test native repeat C1 → Native repeat** holds C1 in the native arpeggiator for one second, independently of hardware mapping; the diagnostic timer only releases that held note.

## Credits and scope

Based on Eric Ahrens' MIT-licensed controller work and Bitwig's extension framework, with the existing R. Hawtin customizations and additions in this fork. Multi-clip targeting and fine-cursor nudging were adapted from **Oiko Audio / David Fredman's Oikontrol v2.23.0**. Copyright notices are preserved in [LICENSE](LICENSE).

The separate BitX `()LDR` preset-loading commands are not part of this extension; those changes belong to the BitX project. This repository documents and builds the Akai Fire extension.

Native input diagnostics also provide **Test plain native C1** (arpeggiator bypassed) and **Test native octave 1** to distinguish input routing from arpeggiator generation. Select and native repeat use the same rack connection, independently of the clip being edited. If both native diagnostic tests are silent while Test C1 works, check that Fire’s native MIDI input is enabled in Bitwig.
