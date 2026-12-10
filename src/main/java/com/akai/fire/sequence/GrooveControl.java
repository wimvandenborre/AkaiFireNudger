package com.akai.fire.sequence;

import com.akai.fire.display.OledDisplay;
import com.bitwig.extension.controller.api.*;
import java.util.*;
import java.util.function.Consumer;

/** Two controls: groove and amount, applied to the selected rack clip. */
final class GrooveControl {
    private final ControllerHost host;
    private final DrumSequenceMode parent;
    private final OledDisplay oled;
    private final GrooveBatch batch;
    private final DrumClipWindow window;
    private final NativeGroovePort port;
    private final MulticlipTarget multidrum;
    private final NativeGrooveChild[] children;
    private final Consumer<String> log;
    private static final GrooveShapes.Shape[] PRESETS = {
            GrooveShapes.Shape.LOGIC_16A, GrooveShapes.Shape.LOGIC_16B, GrooveShapes.Shape.LOGIC_16C,
            GrooveShapes.Shape.LOGIC_16D, GrooveShapes.Shape.LOGIC_16E};
    private GrooveShapes.Shape shape=GrooveShapes.Shape.LOGIC_16C;
    private GrooveVelocity velocity=GrooveVelocity.defaults();
    private GrooveVelocityPreferences velocityPreferences;
    private int amount;
    private boolean amountField,shown;
    private boolean locked=true;
    private long noteRevision;
    private String message="Drum clip - 0% = original timing";
    private long request;
    private String lastAlert="";

    GrooveControl(ControllerHost host, DrumClipWindow window, DrumSequenceMode parent, MulticlipTarget multidrum, Consumer<String> log) {
        this.host = host;
        this.parent = parent;
        this.window = window;
        this.log = log;
        oled = parent.getOled();
        batch = new GrooveBatch(host::scheduleTask, this::context, this::status);
        this.multidrum = multidrum;
        port = multidrum == null ? new NativeGroovePort(host, window) : null;
        children = multidrum == null ? new NativeGrooveChild[0] : new NativeGrooveChild[MulticlipTarget.LANES];
        for (int lane = 0; lane < children.length; lane++) children[lane] = new NativeGrooveChild(host, lane, log);
    }
    private void status(String text) {
        message=text;log.accept("GROOVE_CLIP "+text);
        boolean progress=text.startsWith("Reading clip")||text.startsWith("Updating clip")
                ||text.matches("[0-9]+ clips:.*")||text.endsWith("Notes still changing");
        if(!progress&&!text.equals(lastAlert)){lastAlert=text;host.showPopupNotification(text);}
        if(progress)lastAlert="";
        show();
    }
    void initLock() {
        host.getPreferences().getEnumSetting("Groove lock", "Sequencer",new String[]{"On","Off"},"On")
                .addValueObserver(value->{locked="On".equals(value);if(locked)notesEdited();});
        initVelocity();
        pollLock();
    }
    private void initVelocity() {
        velocityPreferences=new GrooveVelocityPreferences(host.getPreferences(),(next,userEdit)->{
            boolean different=!velocity.equals(next);velocity=next;
            log.accept("GROOVE_VELOCITY enabled="+next.enabled()+" amount="+next.amount()
                    +" min="+next.min()+" max="+next.max()+" phase="+next.phase()+" userEdit="+userEdit);
            if (!userEdit || !different) return;
            invalidate();
            long ticket=++request;
            host.scheduleTask(()->{if(ticket==request)apply();},150);
        });
    }
    private void pollLock() {
        host.scheduleTask(()->{
            if(locked&&batch.captured()&&!batch.failed()&&!batch.busy()) {
                invalidate();if(batch.captured())batch.reconcile();
            }
            pollLock();
        },500);
    }
    void notesEdited() {
        if(!locked||!batch.captured()||batch.failed())return;
        batch.notesEdited(editedChild());long ticket=++noteRevision;
        host.scheduleTask(()->{
            if(locked&&ticket==noteRevision&&batch.captured())batch.reconcile();
        },150);
    }
    private int editedChild() {
        if (multidrum == null) return 0;
        var targets = multidrum.grooveChildren();
        for (int index = 0; index < targets.size(); index++) {
            if (targets.get(index).lane() + MulticlipTarget.FIRST_NOTE == multidrum.midiNote()) return index;
        }
        return -1;
    }

    private String context() {
        if (multidrum == null) return parent.clipReady() ? Long.toString(window.revision()) : "";
        String scene = multidrum.grooveContext();
        if (scene.isEmpty()) return "";
        return scene + ":" + parent.getGridResolution() + ":" + multidrum.grooveChildren().stream()
                .map(child -> child.lane() + "/" + child.position()).toList();
    }

    void loopLengthChanged() {
        if (batch.captured()) reset("Loop length changed - Amount reset to 0%");
    }

    void visible(boolean visible) {
        if(visible&&!shown&&batch.failed())reset("New baseline - turn Amount to apply");
        shown=visible;show();
    }
    void invalidate() {
        if(batch.captured()&&!batch.context().equals(context()))reset("Clip or grid changed - Amount reset to 0%");
    }
    void deactivate(){reset("Drum clip - 0% = original timing");}
    private void reset(String text) {
        request++;batch.discard();velocityPreferences.deactivate();amount=0;message=text;show();
    }
    void turn(int delta) {
        invalidate();
        if(amountField)amount=Math.max(0,Math.min(100,amount+delta));
        else shape=PRESETS[Math.floorMod(Arrays.asList(PRESETS).indexOf(shape)+delta,PRESETS.length)];
        show();
        long ticket=++request;
        host.scheduleTask(()->{if(ticket==request)apply();},150);
    }
    void press(){amountField=!amountField;show();}
    private GrooveSettings settings() {
        return GrooveSettings.forController(shape,amount,velocity);
    }
    private void apply() {
        velocity=velocityPreferences.activate();
        log.accept("GROOVE_REQUEST shape="+shape.id()+" amount="+amount
                +" velocityEnabled="+velocity.enabled()+" velocityAmount="+velocity.amount()
                +" effectiveVelocityAmount="+settings().velocity().amount());
        if(batch.failed()){message="Clip changed - reopen groove to continue";show();return;}
        if(batch.captured()){batch.update(settings());return;}
        if(amount==0)return;
        String key=context();
        if (key.isEmpty() || (multidrum == null && !window.ready())) {
            message = "Select a ready, aligned drum clip";
            show();
            return;
        }
        List<GrooveSession.Port> ports;
        if (multidrum == null) {
            ports = List.of(port);
        } else {
            double grid = parent.getGridResolution();
            ports = multidrum.grooveChildren().stream().map(child -> children[child.lane()].forTarget(child, grid)).toList();
            if (ports.isEmpty()) {
                message = "No child clips in this scene";
                show();
                return;
            }
        }
        batch.start(ports, key, settings());
        batch.prioritize(editedChild());
    }
    private void show() {
        if(shown)oled.paramInfo((amountField?"  ":"> ")+shape.label,
                (amountField?"> ":"  ")+amount+"%","");
    }
}
