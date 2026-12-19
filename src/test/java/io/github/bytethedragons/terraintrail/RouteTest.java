package io.github.bytethedragons.terraintrail;
import java.util.*;
import io.github.bytethedragons.terraintrail.Route.P;
import io.github.bytethedragons.terraintrail.Route.Step;
public final class RouteTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 static void reject(Runnable r){try{r.run();}catch(IllegalArgumentException ex){return;}throw new AssertionError("Rejection expected");}
 static void continuity(List<P> r){
  Set<P> seen=new HashSet<>();
  for(int i=0;i<r.size();i++){var p=r.get(i);check(seen.add(new P(p.x(),0,p.z())));
   if(i>0){var q=r.get(i-1);check(Math.abs(q.x()-p.x())+Math.abs(q.z()-p.z())==1);}}
 }
 static void steps(List<Step> result){
  for(int i=1;i<result.size();i++){
   Step a=result.get(i-1),b=result.get(i);int rise=b.p().y()-a.p().y();
   check(Math.abs(rise)<=1);
   if(rise>0)check(b.dx()==b.p().x()-a.p().x()&&b.dz()==b.p().z()-a.p().z());
   if(rise<0)check(a.dx()==a.p().x()-b.p().x()&&a.dz()==a.p().z()-b.p().z());
  }
 }
 public static void main(String[] args){
  List<P> control=List.of(new P(-6,66,-2),new P(5,69,-2),new P(5,71,7),new P(12,75,7));
  List<P> linear=Route.raster(control,false),curve=Route.raster(control,true);
  check(!curve.equals(linear));continuity(curve);continuity(linear);
  for(P p:control) check(curve.stream().anyMatch(q->Math.hypot(p.x()-q.x(),p.z()-q.z())<=2));
  check(curve.getFirst().equals(control.getFirst())&&curve.getLast().equals(control.getLast()));
  var r=Route.raster(List.of(new P(0,63,0),new P(8,67,0)),false);
  var up=Route.grade(r,new int[]{63,63,65,65,65,66,66,66,67},1,true);
  steps(up);check(up.getFirst().p().y()==63&&up.getLast().p().y()==67);
  var rev=new ArrayList<>(r); Collections.reverse(rev);
  steps(Route.grade(rev,new int[]{67,66,66,66,65,65,65,63,63},1,true));
  var peak=Route.raster(List.of(new P(0,63,0),new P(2,63,0)),false);
  reject(()->Route.grade(peak,new int[]{63,64,63},0,true));
  check(Route.grade(peak,new int[]{63,64,63},1,true).get(1).p().y()==63);
  reject(()->Route.grade(Route.raster(List.of(new P(0,65,0),new P(2,68,0)),false),new int[]{65,66,68},3,true));
  reject(()->Route.raster(List.of(new P(0,63,0),new P(5,63,0),new P(2,64,0)),false));
  reject(()->Route.raster(List.of(new P(0,63,0),new P(750,63,0)),false));
  check(Route.raster(List.of(new P(0,63,0),new P(749,63,0)),false).size()==750);
  System.out.println("RouteTest: OK");
 }
}
