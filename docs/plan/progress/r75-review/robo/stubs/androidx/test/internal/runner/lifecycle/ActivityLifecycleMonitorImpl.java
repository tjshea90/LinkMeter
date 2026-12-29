package androidx.test.internal.runner.lifecycle;

public final class ActivityLifecycleMonitorImpl implements androidx.test.runner.lifecycle.ActivityLifecycleMonitor {
 private final java.util.Map<android.app.Activity,androidx.test.runner.lifecycle.Stage> m=new java.util.LinkedHashMap<>();
 public void addLifecycleCallback(androidx.test.runner.lifecycle.ActivityLifecycleCallback c){} public void removeLifecycleCallback(androidx.test.runner.lifecycle.ActivityLifecycleCallback c){}
 public androidx.test.runner.lifecycle.Stage getLifecycleStageOf(android.app.Activity a){return m.get(a);}
 public java.util.Collection<android.app.Activity> getActivitiesInStage(androidx.test.runner.lifecycle.Stage s){ java.util.List<android.app.Activity> l=new java.util.ArrayList<>(); for(java.util.Map.Entry<android.app.Activity,androidx.test.runner.lifecycle.Stage> e:m.entrySet()) if(e.getValue()==s) l.add(e.getKey()); return l; }
 public void signalLifecycleChange(androidx.test.runner.lifecycle.Stage s, android.app.Activity a){ m.put(a,s); } }
