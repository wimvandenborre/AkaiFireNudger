package com.akai.fire.sequence;

import java.util.*;
import static com.akai.fire.sequence.GrooveSessionChecks.*;

/** Counts actual protocol reads and proves local edits do not wait for unrelated children. */
public final class GrooveLatencyChecks {
    static final class Clock implements GrooveBatch.Scheduler {
        record Task(long at,long order,Runnable work) {}
        final PriorityQueue<Task> tasks=new PriorityQueue<>(Comparator.comparingLong(Task::at).thenComparingLong(Task::order));
        long now,order;
        public void later(Runnable work,int millis){tasks.add(new Task(now+millis,order++,work));}
        void drain(){int count=0;while(!tasks.isEmpty()){
            Task task=tasks.remove();now=task.at();task.work().run();check(++count<10000,"bounded timed batch");
        }}
    }
    static final class TimedGroup {
        final Clock clock=new Clock();
        final List<TimedPort> ports=new ArrayList<>();
        String context="fixed scene";
        final GrooveBatch batch=new GrooveBatch(clock,()->context,s->{});
        long firstWrite=-1;
        int completedCaptures;
        TimedGroup(boolean independent) {
            for(int i=0;i<16;i++)ports.add(new TimedPort(independent,i));
        }
        final class TimedPort implements GrooveSession.Port {
            final Fake clip=new Fake();final boolean independent;
            int captureMillis=1000;boolean failCapture;
            TimedPort(boolean independent,int lane) {
                this.independent=independent;
                clip.notes=List.of(note("a",.25,36+lane),note("b",.75,36+lane));
            }
            public boolean independentCapture(){return independent;}
            public void capture(java.util.function.Consumer<GrooveSession.Read> complete,java.util.function.Consumer<String> failed) {
                Runnable finish=()->{
                    completedCaptures++;
                    if(failCapture)failed.accept("Injected capture failure");else complete.accept(clip.snapshot());
                };
                if(captureMillis<0)finish.run();else clock.later(finish,captureMillis);
            }
            public void read(java.util.function.Consumer<GrooveSession.Read> complete,java.util.function.Consumer<String> failed) {
                clip.reads++;clock.later(()->complete.accept(clip.snapshot()),5);
            }
            public void move(GrooveSafety.Move move) {
                check(completedCaptures==ports.size(),"all independent baselines finish before any writes");
                if(firstWrite<0)firstWrite=clock.now;
                clip.move(move);
            }
            public void schedule(Runnable work,int millis){clock.later(work,millis);}
            public void release(){clip.release();}
        }
        void start(){batch.start(new ArrayList<GrooveSession.Port>(ports),context,GrooveBatchChecks.settings(1));}
        int writes(){return ports.stream().mapToInt(p->p.clip.writes).sum();}
    }

    static void independentCapture() {
        TimedGroup serial=new TimedGroup(false);serial.start();serial.clock.drain();
        TimedGroup parallel=new TimedGroup(true);parallel.start();parallel.clock.drain();
        check(serial.firstWrite>=16000,"shared-cursor capture retains serialized access");
        check(parallel.firstWrite<2000&&parallel.clock.now<4000,
                "16 independent one-second captures overlap instead of accumulating 16 seconds");
        check(parallel.writes()==serial.writes()&&parallel.writes()==32,"parallel capture retains every intended edit");
        for(int i=0;i<16;i++)check(parallel.ports.get(i).clip.notes.equals(serial.ports.get(i).clip.notes),
                "parallel and serialized batches produce identical notes");
        parallel.batch.update(GrooveBatchChecks.settings(0));parallel.clock.drain();
        for(var port:parallel.ports)check(port.clip.notes.get(0).start()==.25,"parallel capture preserves original restoration");
        TimedGroup blocked=new TimedGroup(true);blocked.ports.get(15).clip.recording=true;blocked.start();blocked.clock.drain();
        check(blocked.writes()==0,"a recording child blocks all writes after concurrent capture");
        TimedGroup failed=new TimedGroup(true);failed.ports.get(7).failCapture=true;failed.start();failed.clock.drain();
        check(failed.batch.failed()&&failed.writes()==0,"a failed independent capture stops every child before writing");
        TimedGroup cancelled=new TimedGroup(true);cancelled.start();cancelled.batch.discard();cancelled.clock.drain();
        check(!cancelled.batch.captured()&&cancelled.writes()==0,"discard ignores every late independent capture callback");
        TimedGroup changed=new TimedGroup(true);changed.start();changed.context="another scene";changed.clock.drain();
        check(changed.batch.failed()&&changed.writes()==0,"a scene change cancels concurrent capture before any writes");
        TimedGroup synchronous=new TimedGroup(true);for(var port:synchronous.ports)port.captureMillis=-1;
        synchronous.start();synchronous.clock.drain();
        check(!synchronous.batch.failed()&&synchronous.writes()==32,"synchronous captures cannot mistake unstarted children for failures");
        TimedGroup latest=new TimedGroup(true);latest.start();latest.batch.update(GrooveBatchChecks.settings(.5));latest.clock.drain();
        for(var port:latest.ports)check(port.clip.notes.get(0).start()==.265625,"capture applies the latest knob value without recapturing");
        TimedGroup edited=new TimedGroup(true);edited.ports.get(15).captureMillis=2000;edited.start();
        edited.clock.later(()->{
            var clip=edited.ports.get(0).clip;var notes=new ArrayList<>(clip.notes);
            notes.add(note("new",1.25,36));clip.notes=notes;edited.batch.notesEdited(0);
        },1500);
        edited.clock.drain();
        check(!edited.batch.failed()&&edited.ports.get(0).clip.notes.get(2).start()==1.28125,
                "notes edited after one lane captures are reconciled before the initial group apply");
        System.out.println("16-child timing simulation: first write "+serial.firstWrite+" ms serialized, "+parallel.firstWrite+" ms independent.");
    }
    static void tick(GrooveBatchChecks.Fixture f) {
        if(!f.queue.isEmpty())f.queue.remove().run();
        for(var clip:f.clips)if(!clip.queue.isEmpty())clip.tick();
    }
    static void resetReads(GrooveBatchChecks.Fixture f){for(var clip:f.clips)clip.reads=0;}
    static void add(GrooveBatchChecks.Fixture f,int child) {
        var clip=f.clips.get(child);var notes=new ArrayList<>(clip.notes);
        notes.add(note("new",1.25,36+child));clip.notes=notes;
    }
    public static void main(String[] args) {
        independentCapture();
        var f=new GrooveBatchChecks.Fixture();f.start(1);f.drain();resetReads(f);
        int writes=f.writes();f.batch.reconcile();f.drain();
        for(var clip:f.clips)check(clip.reads==1,"unchanged child needs only one comparison read");
        check(f.writes()==writes,"idle scan never writes");
        resetReads(f);f.batch.update(GrooveBatchChecks.settings(1));f.drain();
        for(var clip:f.clips)check(clip.reads==1,"unchanged settings result skips second write-pass visit");
        resetReads(f);int before=f.clips.get(2).writes;
        f.batch.notesEdited(2);add(f,2);f.batch.reconcile();
        int ticks=0;while(f.clips.get(2).writes==before){tick(f);check(ticks++<100,"bounded priority write");}
        check(f.clips.get(0).reads==0&&f.clips.get(1).reads==0,"edited last child writes before unrelated child reads");
        f.drain();
        check(f.clips.get(2).notes.get(2).start()==1.28125,"priority new note receives original-based groove");
        check(f.clips.get(0).reads==1&&f.clips.get(1).reads==1,"unchanged children skip re-preflight/write after local edit");
        // A settings change during reconciliation must still preflight every child before any new writes.
        f=new GrooveBatchChecks.Fixture();f.start(1);f.drain();writes=f.writes();
        f.batch.notesEdited(2);add(f,2);f.batch.reconcile();
        f.clips.get(0).recording=true;f.batch.update(GrooveBatchChecks.settings(.5));f.drain();
        check(f.writes()==writes,"pending global settings retains all-child recording guard");
        // Interrupted local preparation retains pending work even if the next read matches adopted content.
        f=new GrooveBatchChecks.Fixture();f.start(1);f.drain();resetReads(f);f.batch.notesEdited(2);add(f,2);
        before=f.clips.get(2).writes;f.batch.reconcile();
        ticks=0;while(f.clips.get(2).reads<3){tick(f);check(ticks++<100,"reach local reconcile");}
        // Inject another known edit during the local pass, then resume with a different priority.
        f.batch.notesEdited(1);f.batch.reconcile();f.drain();
        check(!f.batch.failed()&&f.clips.get(2).writes>before,"interrupted repair is not lost");
        // A temporarily blocked local repair must be retried even after its baseline was adopted.
        f=new GrooveBatchChecks.Fixture();f.start(1);f.drain();writes=f.writes();
        f.batch.notesEdited(2);add(f,2);f.clips.get(2).playing=true;f.batch.reconcile();f.drain();
        check(f.writes()==writes&&!f.batch.failed(),"local playing restriction blocks writes");
        f.clips.get(2).playing=false;f.batch.reconcile();f.drain();
        check(f.clips.get(2).notes.get(2).start()==1.28125,"blocked pending repair resumes without another note edit");
        // Target changes cancel the fast path before it can write.
        f=new GrooveBatchChecks.Fixture();f.start(1);f.drain();writes=f.writes();
        f.batch.notesEdited(2);add(f,2);f.batch.reconcile();f.context="different-scene";f.drain();
        check(f.writes()==writes&&f.batch.failed(),"fast repair retains context guard");
        System.out.println("Groove latency checks passed: selected-child priority, one-read unchanged clips, no redundant write pass, global preflight and interruption/context safety.");
    }
}
