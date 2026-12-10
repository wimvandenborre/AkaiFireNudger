package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.ControllerHost;
import com.bitwig.extension.controller.api.CursorTrack;
import java.util.List;
import java.util.function.Consumer;

/** Owns one pinned native timing cursor for a child while the Fire edits other lanes. */
final class NativeGrooveChild {
    private final ControllerHost host;
    private final CursorTrack track;
    private final DrumClipWindow window;
    private final NativeGroovePort port;
    private final ClipSceneSeek seek = new ClipSceneSeek();
    private final Consumer<String> log;
    private long generation;
    private boolean positioned;

    NativeGrooveChild(ControllerHost host, int lane, Consumer<String> log) {
        this.host = host;
        this.log = log;
        String id = "FIRE_NATIVE_GROOVE_" + lane;
        track = host.createCursorTrack(id, "Fire child groove", 0, 16, false);
        track.position().markInterested();
        track.isPinned().set(true);
        window = DrumClipWindow.child(host, track, id + "_CLIP", MulticlipTarget.FIRST_NOTE + lane);
        window.clip.isPinned().markInterested();
        port = new NativeGroovePort(host, window);
    }

    GrooveSession.Port forTarget(MulticlipTarget.GrooveChild target, double grid) {
        return new GrooveSession.Port() {
            @Override
            public void capture(Consumer<GrooveSession.Read> done, Consumer<String> failed) {
                seek.reset();
                positioned = false;
                window.clip.isPinned().set(false);
                window.grid(grid);
                track.selectChannel(target.track());
                await(++generation, target, 0, done, failed);
            }

            @Override public boolean independentCapture() { return true; }

            @Override
            public void read(Consumer<GrooveSession.Read> done, Consumer<String> failed) {
                if (matches(target)) port.read(done, failed);
                else failed.accept("Child clip changed");
            }

            @Override
            public void move(GrooveSafety.Move move) {
                if (!matches(target)) throw new IllegalStateException("Child clip changed");
                port.move(move);
            }

            @Override public void adopt(List<GrooveEngine.Note> notes) { port.adopt(notes); }
            @Override public void schedule(Runnable work, int millis) { host.scheduleTask(work, millis); }

            @Override
            public void release() {
                generation++;
                port.release();
                window.clip.isPinned().set(false);
            }
        };
    }

    private boolean matches(MulticlipTarget.GrooveChild target) {
        return target.track().exists().get() && target.track().position().get() == target.position()
                && track.position().get() == target.position()
                && window.clip.exists().get()
                && window.clip.getTrack().position().get() == target.position()
                && window.clip.clipLauncherSlot().sceneIndex().get() == target.scene();
    }

    private void await(long ticket, MulticlipTarget.GrooveChild target, int attempt,
                       Consumer<GrooveSession.Read> done, Consumer<String> failed) {
        host.scheduleTask(() -> {
            if (ticket != generation) return;
            if (!target.track().exists().get() || target.track().position().get() != target.position()) {
                failed.accept("Child track changed");
            } else if (matches(target) && !positioned) {
                window.clip.isPinned().set(true);
                window.refresh();
                positioned = true;
                await(ticket, target, attempt, done, failed);
            } else if (matches(target) && window.ready()) {
                port.capture(done, failed);
            } else if (attempt < 40) {
                boolean progressed = track.position().get() == target.position() && !matches(target)
                        && seek.advance(window.clip, target.position(), target.scene(), log);
                await(ticket, target, progressed ? 0 : attempt + 1, done, failed);
            } else {
                failed.accept("Child " + (target.lane() + 1) + " needs a ready, grid-aligned clip");
            }
        }, 75);
    }
}
