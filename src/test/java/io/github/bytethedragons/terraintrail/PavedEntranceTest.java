package io.github.bytethedragons.terraintrail;
import java.util.*;
import static io.github.bytethedragons.terraintrail.AutoTrail.*;
import io.github.bytethedragons.terraintrail.Route.P;

final class PavedEntranceTest {
 static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
 static int terrain(int x,int y,int z){
  if(x==427&&(y==9||y==10)&&z==-235)return LOCKED;
  if((x==429||x==430)&&z>=-236&&z<=-234&&y==11)return PAVED;
  if(x>=428&&x<=430&&z>=-236&&z<=-234&&(y==8||y==7))return PAVED;
  if(x>=431&&x<=435&&y<=8)return ROCK;
  return y<=6?ROCK:AIR;
 }
 static AutoTrail solver(Probe terrain){return new AutoTrail(terrain,-64,192,3,12,true,true);}
 public static void main(String[] args){
  var near=new P(428,8,-235);var middle=new P(430,8,-235);var end=new P(435,8,-235);
  var s=solver(PavedEntranceTest::terrain);
  var path=s.plan(List.of(near,middle,end));
  check(path.anchors().equals(List.of(near,middle,end)),"entrance points at their exact elevations");
  check(path.path().size()==8,"no detour or depression");
  check(path.path().stream().allMatch(p->p.p().y()==8),"flat transition");
  check(path.deck().stream().filter(t->t.p().x()<=430).anyMatch(t->t.paved()),"paved area recorded as read only");
  check(s.fit(middle).paved()&&s.fit(middle).top()==10,"two actual clearance blocks are accepted under the roof");
  check(s.fit(new P(427,8,-235))==NO,"never route through door block");
  var reverse=solver(PavedEntranceTest::terrain).plan(List.of(end,middle,near));
  check(reverse.path().size()==8,"level entry in both directions");
  check(solver((x,y,z)->x==430&&y==9&&z==-235?LOCKED:terrain(x,y,z)).fit(middle)==NO,"no excavation in entrance");
  check(solver((x,y,z)->x==430&&y==9&&z==-234?WATER:terrain(x,y,z)).fit(middle)==NO,"still refuses water near the entrance");
  // An immutable full high step cannot take the place of a generated stair.
  // Force a tight corridor: elevated grass must serve as the first landing.
  Probe cliff=(x,y,z)->z!=0?LOCKED:x<=2&&y<=7?ROCK:x>2&&y==8?PAVED:x>2&&y<=7?ROCK:AIR;
  var high=List.of(new P(0,7,0),new P(5,8,0));
  var step=new AutoTrail(cliff,-64,100,1,8,true,false).plan(high);
  for(int i=1;i<step.path().size();i++){
   P a=step.path().get(i-1).p(),b=step.path().get(i).p();
   check(!(b.y()>a.y()&&cliff.read(b.x(),b.y(),b.z())==PAVED),"no full-height jump onto paving");
  }
  check(step.anchors().equals(high),"uses a constructed preceding ramp instead of detouring");
  System.out.println("PAVED ENTRANCE OK: exact points, both directions, roof, wet/door protection, preceding ramp");
 }
}
