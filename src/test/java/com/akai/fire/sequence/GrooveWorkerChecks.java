package com.akai.fire.sequence;

import com.bitwig.extension.controller.api.*;
import java.lang.reflect.*;
import java.util.*;
import static com.akai.fire.sequence.GrooveHostChecks.*;

/** Exercises private cursor navigation, without slot selection or launching. */
public final class GrooveWorkerChecks {
    static final class WorkerApi extends Api {
        boolean delayNavigation, navigationPending;
        int missingScene=-1;
        WorkerApi(String name){super(name);}
        @Override WorkerApi node(String key){return (WorkerApi)nodes.computeIfAbsent(key,k->new WorkerApi(name+"."+k));}
        @Override public Object invoke(Object proxy,Method method,Object[] args) {
            String op=method.getName();
            if(op.equals("createCursorTrack"))return node("track:"+args[0]).proxy(CursorTrack.class);
            if(op.equals("createLauncherCursorClip")) {
                WorkerApi clip=node("clip:"+args[0]);
                clip.node("exists").value=true;
                clip.node("getLoopStart").value=0.0;clip.node("getLoopLength").value=4.0;
                clip.node("isLoopEnabled").value=true;
                return clip.proxy(PinnableCursorClip.class);
            }
            if(op.equals("createEqualsValue")) {
                Clip source=(Clip)args[0];
                return Proxy.newProxyInstance(BooleanValue.class.getClassLoader(),new Class<?>[]{BooleanValue.class},
                        (p,m,a)->m.getName().equals("get")
                                ? Boolean.TRUE.equals(node("exists").value) && source.exists().get()
                                && Objects.equals(node("getTrack").node("position").value,source.getTrack().position().get())
                                && Objects.equals(node("clipLauncherSlot").node("sceneIndex").value,source.clipLauncherSlot().sceneIndex().get())
                                : null);
            }
            if(op.equals("selectChannel")) {
                Track target=(Track)args[0];int position=target.position().get();node("position").value=position;
                for(var entry:nodes.entrySet())if(entry.getKey().startsWith("clip:")) {
                    var clip=entry.getValue();clip.node("getTrack").node("position").value=position;
                    clip.node("clipLauncherSlot").node("sceneIndex").value=0;
                }
                return null;
            }
            if(op.equals("selectFirst")||op.equals("selectNext")||op.equals("selectPrevious")) {
                var scene=node("clipLauncherSlot").node("sceneIndex");int value=scene.value==null?0:(int)scene.value;
                check(!navigationPending,"a cursor cannot navigate again before its previous move is observed");
                int next=op.equals("selectFirst")?0:value+(op.equals("selectNext")?1:-1);
                if(next==missingScene)next+=op.equals("selectPrevious")?-1:1;
                final int destination=next;
                if(delayNavigation) {
                    navigationPending=true;queue.add(()->queue.add(()->{
                        scene.value=destination;navigationPending=false;
                    }));
                } else scene.value=destination;
                calls.add(name+"."+op);return null;
            }
            if(op.equals("selectClip")) {
                // Bitwig can ignore this for independently pinned MIDI cursors.
                // Copying the source scene here hid the live groove-capture failure.
                calls.add(name+".selectClip");return null;
            }
            return super.invoke(proxy,method,args);
        }
    }
    public static void main(String[] args) {
        calls.clear();queue.clear();WorkerApi host=new WorkerApi("host");
        GrooveClipWorker worker=new GrooveClipWorker(host.proxy(ControllerHost.class),s->{});
        WorkerApi track=new WorkerApi("child");track.node("exists").value=true;track.node("position").value=3;
        var target=new MulticlipTarget.GrooveChild(2,track.proxy(Track.class),3,5);
        boolean[] ready={false};List<String> failures=new ArrayList<>();
        worker.prepare(target,()->ready[0]=true,failures::add);drain();
        check(ready[0]&&failures.isEmpty()&&worker.matches(target),"private worker reaches exact child scene");
        check(worker.nudge.pitch()==38,"worker uses positional child drum pitch");
        int navigation=calls.size();worker.prepare(target,()->{},failures::add);
        check(calls.size()==navigation,"readback on current target does not navigate again");
        ready[0]=false;
        var distant=new MulticlipTarget.GrooveChild(2,target.track(),3,70);
        worker.prepare(distant,()->ready[0]=true,failures::add);drain();
        check(ready[0]&&failures.isEmpty()&&worker.matches(distant),"groove worker can reach later scenes beyond the old retry count");
        WorkerApi fine=host.node("track:FIRE_GROOVE_WORKER").node("clip:FIRE_GROOVE_WORKER_FINE");
        fine.delayNavigation=true;ready[0]=false;
        worker.prepare(target,()->ready[0]=true,failures::add);drain();
        check(ready[0]&&failures.isEmpty()&&worker.matches(target),
                "coarse and fine cursors reach the same scene despite independent delayed observations");
        fine.missingScene=4;ready[0]=false;
        worker.prepare(new MulticlipTarget.GrooveChild(2,target.track(),3,4),()->ready[0]=true,failures::add);drain();
        check(!ready[0]&&failures.size()==1,"a missing fine-cursor target fails before any groove read or write");
        fine.missingScene=-1;failures.clear();
        ready[0]=false;
        worker.prepare(new MulticlipTarget.GrooveChild(2,target.track(),3,7),()->ready[0]=true,failures::add);
        worker.cancel();drain();check(!ready[0],"stale navigation cancelled");
        check(calls.stream().noneMatch(s->s.endsWith(".select")||s.endsWith(".showInEditor")||s.endsWith(".selectSlot")||s.endsWith(".launch")),"worker never changes editor slot selection or launches clips");
        check(calls.stream().noneMatch(s->s.endsWith(".selectClip")),"worker does not rely on ignored clip-copy selection");
        inspectIgnoredSelection();
        independentWorkers();
        System.out.println("Groove worker checks passed: private child/scene navigation, pitch, readback reuse, cancellation and no launcher/editor actions.");
    }

    static void independentWorkers() {
        calls.clear();queue.clear();WorkerApi host=new WorkerApi("laneHost");
        List<GrooveClipWorker> workers=new ArrayList<>();List<MulticlipTarget.GrooveChild> targets=new ArrayList<>();
        List<String> failures=new ArrayList<>();int[] ready={0};
        for(int lane=0;lane<16;lane++) {
            WorkerApi child=new WorkerApi("child"+lane);child.node("exists").value=true;child.node("position").value=lane;
            var target=new MulticlipTarget.GrooveChild(lane,child.proxy(Track.class),lane,4);
            var worker=new GrooveClipWorker(host.proxy(ControllerHost.class),s->{},"LANE_WORKER_"+lane);
            targets.add(target);workers.add(worker);worker.prepare(target,()->ready[0]++,failures::add);
        }
        drain();check(ready[0]==16&&failures.isEmpty(),"all lane workers prepare independently");
        calls.clear();
        for(int pass=0;pass<3;pass++)for(int lane=0;lane<16;lane++) {
            var worker=workers.get(lane);var target=targets.get(lane);
            check(worker.matches(target),"preparing another child must not move an established lane cursor");
            worker.prepare(target,()->{},failures::add);
        }
        check(queue.isEmpty()&&calls.isEmpty(),"preflight, writes and idle scans reuse pinned lanes without navigation or settling waits");
    }

    static void inspectIgnoredSelection() {
        calls.clear();queue.clear();WorkerApi host=new WorkerApi("inspectionHost");
        GrooveClipWorker worker=new GrooveClipWorker(host.proxy(ControllerHost.class),s->{});
        WorkerApi child=new WorkerApi("inspectionChild");child.node("exists").value=true;child.node("position").value=3;
        var target=new MulticlipTarget.GrooveChild(2,child.proxy(Track.class),3,5);
        MulticlipTarget.GrooveChild[] requested={target};
        List<String> failures=new ArrayList<>();
        worker.prepare(target,()->{},failures::add);drain();
        GrooveHostPort port=new GrooveHostPort(host.proxy(ControllerHost.class),worker.track,worker.clip,
                ()->worker.matches(requested[0]),()->.25,worker.nudge);
        WorkerApi inspector=host.node("track:FIRE_GROOVE_TARGET");
        inspector.node("clip:FIRE_GROOVE_SCOPE").drumNotes=new HashSet<>();
        inspector.node("clip:FIRE_GROOVE_SCOPE").delayNavigation=true;
        inspector.node("clip:FIRE_GROOVE_INSPECT").delayNavigation=true;
        List<GrooveSession.Read> reads=new ArrayList<>();
        port.capture(reads::add,failures::add);drain();
        check(failures.isEmpty()&&reads.size()==1,
                "inspection and all-pitch scope also reach the child when selectClip is ignored: "+failures);
        check(calls.stream().noneMatch(s->s.endsWith(".moveStep")||s.endsWith(".setStep")||s.endsWith(".clearStep")
                        ||s.endsWith(".showInEditor")||s.endsWith(".selectSlot")||s.endsWith(".launch")),
                "recovering ignored selection captures the baseline without edits or UI selection");
        requested[0]=new MulticlipTarget.GrooveChild(2,target.track(),3,70);
        worker.prepare(requested[0],()->{},failures::add);drain();reads.clear();
        port.capture(reads::add,failures::add);drainNavigation();
        check(failures.isEmpty()&&reads.size()==1,
                "inspection cursors can independently reach a distant scene without a fixed move-count limit: "+failures);
        reads.clear();port.capture(reads::add,failures::add);port.release();drain();
        check(reads.isEmpty()&&failures.isEmpty(),"releasing a capture cancels its pending inspection navigation");
        port.release();
    }

    static void drainNavigation() {
        int callbacks=0;
        while(!queue.isEmpty()) {
            queue.remove().run();
            check(++callbacks<1200,"distant delayed navigation remains bounded");
        }
    }
}
