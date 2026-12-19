package io.github.bytethedragons.terraintrail;

import java.lang.reflect.Proxy;
import java.util.*;
import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.InventoryView;

public final class SlopeProof extends LiquidProof {
    private int test;
    private static final String[] MODES={"MIXED","SLABS","STAIRS"};

    void press(int slot)throws Exception{
        var view=(InventoryView)Proxy.newProxyInstance(getClassLoader(),new Class<?>[]{InventoryView.class},(a,m,q)->switch(m.getName()){
            case "getPlayer" -> player;
            case "getTopInventory" -> menu.get();
            case "convertSlot" -> q[0];
            default -> throw new AssertionError(m.getName());
        });
        var event=new InventoryClickEvent(view,InventoryType.SlotType.CONTAINER,slot,ClickType.LEFT,InventoryAction.PICKUP_ALL);
        getServer().getPluginManager().callEvent(event);
        yes(event.isCancelled(),"GUI handled the click");
    }
    @Override void next()throws Exception{
        if(test==3){getLogger().info("SLOPE_NATIVE_OK all three GUI modes, width, material rules, build and exact undo");Bukkit.shutdown();return;}
        baseline.clear();planned.clear();dialogs.clear();
        target.getCommand("terraintrail").execute(player,"tt",new String[]{"clear"});
        for(int x=-5;x<=18;x++)for(int z=-5;z<=18;z++)for(int y=Y-6;y<=Y+10;y++){
            int top=Y+Math.clamp((x+z)/5,0,5);
            at(x,y,z).setType(y<=top?Material.STONE:Material.AIR,false);
            baseline.put(at(x,y,z),at(x,y,z).getBlockData());
        }
        if(test==0){
            var fringe=at(6,Y,-3);
            place(6,Y,-3,"grass_block[snowy=true]");
            baseline.put(fringe,fringe.getBlockData());
            place(6,Y+1,-3,"snow[layers=2]");
            baseline.put(at(6,Y+1,-3),at(6,Y+1,-3).getBlockData());
        }
        settings=method(target,"state",player);
        set(settings,"world",w.getUID());set(settings,"width",5);set(settings,"auto",false);
        set(settings,"curve",false);set(settings,"terraform",true);
        @SuppressWarnings("unchecked") var points=(List<Object>)field(settings,"points");
        var type=Class.forName("io.github.bytethedragons.terraintrail.Route$P",true,target.getClass().getClassLoader());
        var c=type.getDeclaredConstructor(int.class,int.class,int.class);c.setAccessible(true);
        points.add(c.newInstance(X,Y,Z));
        points.add(c.newInstance(X+12,Y+2,Z));
        points.add(c.newInstance(X+12,Y+5,Z+13));
        if(test==1)set(settings,"auto",true);
        target.getCommand("terraintrail").execute(player,"tt",new String[]{});
        if(test>0){press(40);later(()->waitForPreview(0),3);}
        else waitForPreview(0);
    }
    private void waitForPreview(int attempts)throws Exception{
        var soil=field(settings,"prepared");
        if(soil==null&&field(settings,"failure")==null&&attempts<150){later(()->waitForPreview(attempts+1),3);return;}
        yes(soil!=null,"successful preview "+dialogs);
        yes(((Enum<?>)field(settings,"profile")).name().equals(MODES[test]),"mode selected via GUI");
        var steps=(List<?>)method(soil,"steps");
        int prev=Integer.MIN_VALUE,halves=0;
        for(var step:steps){
            var p=method(step,"p");
            boolean half=(boolean)method(step,"half");
            int h=2*(int)method(p,"y")+(half?1:2);
            if(half)halves++;
            if(test==1&&prev!=Integer.MIN_VALUE)yes(Math.abs(h-prev)<=1,"slab grade has no jumps");
            prev=h;
        }
        if(test<2)yes(halves>0,"mode produced lower slab treads");
        var floor=(Map<?,?>)method(soil,"floor");
        if(test==1)yes((int)method(field(settings,"layout"),"missing")==0,"auto keeps all requested width");
        if(test!=1)yes(floor.containsKey(((long)(X+13)<<32)^((Z-1)&0xffffffffL)),"outside of rising corner is filled");
        Object theme=Class.forName("io.github.bytethedragons.terraintrail.TerrainTrail$Theme",true,target.getClass().getClassLoader()).getEnumConstants()[0];
        var plan=method(target,"materialize",soil,theme,5);
        var entries=(List<?>)method(plan,"changes");
        int nSlabs=(int)method(plan,"slabs"),nStairs=(int)method(plan,"steps");
        if(test==0)yes(nSlabs>0,"mixed uses slabs");
        if(test==1)yes(nSlabs>0&&nStairs==0,"slab-only material");
        if(test==2)yes(nStairs>0&&nSlabs==0,"stair-only material");
        for(var e:entries){
            var p=method(e,"pos");int x=(int)method(p,"x")-X,y=(int)method(p,"y"),z=(int)method(p,"z")-Z;
            planned.put(at(x,y,z),(BlockData)method(e,"next"));
        }
        for(var e:baseline.entrySet())yes(e.getValue().equals(e.getKey().getBlockData()),"preview is read-only");
        press(0);
        if(test==0)later(()->{
            var fringe=at(6,Y,-3);
            yes(field(target,"job")!=null&&!planned.containsKey(fringe),"adjacent grass is not in the planned edits");
            // Model a neighbor-state change observed during the block transaction.
            place(6,Y,-3,"grass_block[snowy=false]");
            place(6,Y+1,-3,"air");
            planned.put(fringe,fringe.getBlockData());
            planned.put(at(6,Y+1,-3),at(6,Y+1,-3).getBlockData());
        },2);
        later(()->awaitBuild(0,nSlabs,nStairs),10);
    }
    private void awaitBuild(int tries,int slabs,int stairs)throws Exception{
        if(field(target,"job")!=null&&tries<40){later(()->awaitBuild(tries+1,slabs,stairs),5);return;}
        yes(field(target,"job")==null,"finished build");
        for(var e:planned.entrySet())yes(e.getValue().equals(e.getKey().getBlockData()),"planned block installed "+e.getKey());
        target.getCommand("terraintrail").execute(player,"tt",new String[]{"undo"});
        later(()->awaitUndo(0,slabs,stairs),12);
    }
    private void awaitUndo(int tries,int slabs,int stairs)throws Exception{
        if((field(target,"job")!=null||field(target,"pendingUndo")!=null)&&tries<40){
            later(()->awaitUndo(tries+1,slabs,stairs),5);return;
        }
        for(var e:baseline.entrySet())yes(e.getValue().equals(e.getKey().getBlockData()),"undo exact "+e.getKey());
        // Evict the runtime cache: redo must come from the persisted journal.
        ((Map<?,?>)field(target,"history")).clear();
        var pos=planned.keySet().stream().filter(block->block.getZ()!=Z-3).findFirst().orElseThrow();
        var old=pos.getBlockData();
        pos.setType(Material.GOLD_BLOCK,false);
        target.getCommand("terraintrail").execute(player,"tt",new String[]{"redo"});
        yes(field(target,"job")==null&&field(target,"pendingUndo")==null,"redo must refuse a later edit");
        yes(pos.getType()==Material.GOLD_BLOCK,"redo must not overwrite edits");
        pos.setBlockData(old,false);
        target.getCommand("terraintrail").execute(player,"tt",new String[]{"redo"});
        later(()->awaitRedo(0,slabs,stairs),12);
    }
    private void awaitRedo(int tries,int slabs,int stairs)throws Exception{
        if((field(target,"job")!=null||field(target,"pendingUndo")!=null)&&tries<40){
            later(()->awaitRedo(tries+1,slabs,stairs),5);return;
        }
        for(var e:planned.entrySet())yes(e.getValue().equals(e.getKey().getBlockData()),"redo exact "+e.getKey());
        ((Map<?,?>)field(target,"history")).clear();
        target.getCommand("terraintrail").execute(player,"tt",new String[]{"undo"});
        later(()->awaitLastUndo(0,slabs,stairs),12);
    }
    private void awaitLastUndo(int tries,int slabs,int stairs)throws Exception{
        if((field(target,"job")!=null||field(target,"pendingUndo")!=null)&&tries<40){
            later(()->awaitLastUndo(tries+1,slabs,stairs),5);return;
        }
        for(var e:baseline.entrySet())yes(e.getValue().equals(e.getKey().getBlockData()),"undo after redo exact "+e.getKey());
        getLogger().info("SLOPE_CASE_OK "+MODES[test]+" width 5; "+slabs+" slabs, "+stairs+
            " stairs; "+baseline.size()+" exact undo positions; persisted redo/undo and conflict refusal");
        test++;later(this::next,2);
    }
}
