package io.github.bytethedragons.terraintrail;
import java.util.*;
import static io.github.bytethedragons.terraintrail.AutoTrail.*;
import io.github.bytethedragons.terraintrail.Route.P;
public final class CurveTest {
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 static Layout run(Probe probe,List<P> points,int width,boolean organic){
  var solver=new AutoTrail(probe,-64,320,width,12,true,organic);
  var plan=solver.plan(points);
  Set<Long> axis=new HashSet<>();
  var steps=plan.path();
  check(steps.getFirst().p().equals(points.getFirst())&&steps.getLast().p().equals(points.getLast()),"ends");
  for(int n=0;n<steps.size();n++){
   var step=steps.get(n);P p=step.p();check(axis.add(key(p)),"loop");
   if(n==0)continue;P q=steps.get(n-1).p();int rise=p.y()-q.y();
   check(dst(p,q)==1&&Math.abs(rise)<=1,"continuity");
   if(rise!=0){var stair=steps.get(rise>0?n:n-1);check(stair.dx()==rise*(p.x()-q.x())&&stair.dz()==rise*(p.z()-q.z()),"stair uphill");}
  }
  for(Tile t:plan.deck()){
   var p=t.p();check(soil(probe.read(p.x(),t.bottom()-1,p.z())),"support");
   for(int y=t.bottom();y<=t.top();y++)check(!blocked(probe.read(p.x(),y,p.z())),"obstacle");
  }
  System.out.printf("width=%d curve=%s axis=%d deck=%d reads=%d%n",width,organic,steps.size(),plan.deck().size(),solver.reads);
  return plan;
 }
 static double offset(Layout p,int dx,int dz){
  return p.path().stream().mapToDouble(s->Math.abs(s.p().x()*dz-s.p().z()*dx)/Math.hypot(dx,dz)).max().orElse(0);
 }
 static void save(Layout r,String name) {
  try(var f=new java.io.PrintWriter(name,java.nio.charset.StandardCharsets.UTF_8)){
   for(var t:r.deck())f.printf("%d,%d,%d,%d%n",t.p().x(),t.p().y(),t.p().z(),t.lateral());
  }catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
 }
 public static void main(String[] args){
  Probe flat=(x,y,z)->y<=64?ROCK:AIR;
  var diagonal=List.of(new P(0,64,0),new P(44,64,41));
  var poly=run(flat,diagonal,3,false);var soft=run(flat,diagonal,3,true);
  System.out.println("maximum diagonal deviation, segments="+offset(poly,44,41)+" curve="+offset(soft,44,41));
  check(offset(soft,44,41)<=1.4 && offset(soft,44,41)<offset(poly,44,41),"straight diagonal should hug axis");
  List<P> capture=List.of(new P(-16,64,-221),new P(-24,64,-210),new P(-25,64,-208),new P(-27,64,-207),new P(-34,64,-200),new P(-41,64,-192),new P(-45,64,-189),new P(-51,64,-185),new P(-55,64,-181),new P(-61,64,-172),new P(-64,64,-166),new P(-68,64,-158),new P(-75,64,-148),new P(-80,64,-140),new P(-88,64,-128));
  if(args.length>0){
   save(run(flat,capture,3,false),args[0]+"/segments.csv");
   save(run(flat,capture,3,true),args[0]+"/courbe.csv");
  }
  for(int width:new int[]{1,3,5})run(flat,capture,width,true);
  Probe hillside=(x,y,z)->z==0&&x>=10&&x<=14&&y>=63&&y<=74?LOCKED:y<=64+Math.clamp(x,0,45)/4?ROCK:AIR;
  var hillsideLayout=run(hillside,List.of(new P(0,64,0),new P(20,69,0),new P(35,72,8),new P(45,75,8)),3,true);
  check(hillsideLayout.path().stream().anyMatch(t->t.dx()!=0||t.dz()!=0),"no stair");
  System.out.println("CurveTest OK");
 }
}
