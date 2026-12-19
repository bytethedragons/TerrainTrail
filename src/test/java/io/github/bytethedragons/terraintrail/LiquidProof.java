package io.github.bytethedragons.terraintrail;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;

public class LiquidProof extends JavaPlugin {
    protected static final int X=96,Y=76,Z=96;
    protected World w;
    protected JavaPlugin target;
    protected Player player;
    protected Object settings;
    private final UUID uuid=UUID.randomUUID();
    protected final AtomicReference<Inventory> menu=new AtomicReference<>();
    protected final Map<Block,BlockData> baseline=new LinkedHashMap<>();
    protected final Map<Block,BlockData> planned=new LinkedHashMap<>();
    protected final List<String> dialogs=new ArrayList<>();
    private int index=0, polls, total, finished;
    record Test(String name,Material fluid,int depth,int width,boolean initialAuto,boolean nearOnly, String theme) {}
    private final List<Test> tests=List.of(
       new Test("Lava lava line 1",Material.LAVA,1,1,true,false,"HARBOR"),
       new Test("Lava bank 3",Material.LAVA,3,3,true,false,"MILL"),
       new Test("Lava bank 5",Material.LAVA,6,5,true,false,"HARBOR"),
       new Test("Lava legacy switches to Auto",Material.LAVA,2,3,false,false,"VILLAGE"),
       new Test("Water line 1",Material.WATER,1,1,true,false,"HARBOR"),
       new Test("Water line 3",Material.WATER,3,3,true,false,"HARBOR"),
       new Test("Water line 5",Material.WATER,7,5,true,false,"ROYAL"),
       new Test("Mixed foliage with dock",Material.AIR,0,3,true,false,"HARBOR"),
       new Test("Lava beside walkway",Material.LAVA,1,3,true,true,"HARBOR")
    );
    Test t;
    @Override public void onEnable(){later(this::start,20);}
    interface Do {void run()throws Exception;}
    void later(Do a,int ticks){
      getServer().getScheduler().runTaskLater(this,()->{
        try{a.run();}catch(Throwable ex){getLogger().severe("LIQUID_PROOF_FAIL "+t+" "+ex);ex.printStackTrace();getServer().shutdown();}
      },ticks);
    }
    void yes(boolean q,String m){if(!q)throw new AssertionError(m);}
    static Object method(Object in,String name,Object...args)throws Exception{
        var q=Arrays.stream(in.getClass().getDeclaredMethods()).filter(m->m.getName().equals(name)&&m.getParameterCount()==args.length).findFirst().orElseThrow();
        q.setAccessible(true);return q.invoke(in,args);
    }
    static Object field(Object in,String name)throws Exception{
        var f=in.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(in);
    }
    static void set(Object in,String name,Object value)throws Exception{
        var f=in.getClass().getDeclaredField(name);f.setAccessible(true);f.set(in,value);
    }
    Block at(int x,int h,int z){return w.getBlockAt(X+x,h,Z+z);}
    void start()throws Exception{
        w=getServer().getWorlds().getFirst();w.setGameRule(GameRules.RANDOM_TICK_SPEED,0);
        target=(JavaPlugin)getServer().getPluginManager().getPlugin("TerrainTrail");
        yes(target!=null&&target.isEnabled()&&target.getDescription().getVersion().equals("1.1.0"),"Plugin loaded");
        for(int cx=4;cx<=9;cx++)for(int cz=4;cz<=8;cz++){w.getChunkAt(cx,cz);w.addPluginChunkTicket(cx,cz,this);}
        player=(Player)Proxy.newProxyInstance(getClassLoader(),new Class<?>[]{Player.class},(a,m,q)->switch(m.getName()){
            case "getUniqueId"->uuid;
            case "getWorld"->w;
            case "hasPermission","isOnline"->true;
            case "getOpenInventory"->Proxy.newProxyInstance(getClassLoader(),new Class<?>[]{InventoryView.class},(i,n,k)->{
                if(n.getName().equals("getTopInventory"))return menu.get();
                throw new AssertionError(n.getName());
            });
            case "openInventory"->{menu.set((Inventory)q[0]);yield null;}
            case "sendMessage"->{for(var o:q)dialogs.add(o instanceof net.kyori.adventure.text.TextComponent tc?tc.content():String.valueOf(o));yield null;}
            case "closeInventory"->{menu.set(null);yield null;}
            default->throw new AssertionError(m.getName());
        });
        next();
    }
    void place(int x,int y,int z,String s){at(x,y,z).setBlockData(Bukkit.createBlockData("minecraft:"+s),false);}
    void next()throws Exception{
      if(index==tests.size()){
        getLogger().info("LIQUID_PROOF_OK "+finished+" Paper cases, "+total+" exact restoration checks");
        Bukkit.shutdown();return;
      }
      t=tests.get(index++);polls=0;baseline.clear();planned.clear();dialogs.clear();
      target.getCommand("terraintrail").execute(player,"terraintrail",new String[]{"clear"});
      for(int x=-5;x<=28;x++)for(int z=-8;z<=8;z++)for(int y=Y-8;y<=Y+5;y++){
         boolean pool=t.nearOnly?x>=7&&x<=14&&z>=2&&z<=5:x>=7&&x<=14&&Math.abs(z)<=6;
         Material m=y<=Y?Material.STONE:Material.AIR;
         if(pool&&y<=Y&&y>Y-t.depth)m=t.fluid;
         at(x,y,z).setType(m,false);
      }
      // A test fixture containing blossoms, leaves and two-block foliage;
      // keep wood trunks and a waterlogged build piece outside the route.
      if(t.fluid==Material.AIR){
        for(int x=4;x<=17;x++)for(int z=-4;z<=4;z++){
          if(x%4==0){place(x,Y+1,z,"oak_leaves[persistent=true]");place(x,Y+2,z,"cherry_leaves[persistent=true]");}
          if(x%4==1){place(x,Y+1,z,"sunflower[half=lower]");place(x,Y+2,z,"sunflower[half=upper]");}
          if(x%4==2)place(x,Y+1,z,"poppy");
          if(x%4==3)place(x,Y+1,z,"short_grass");
        }
        place(10,Y+1,4,"oak_log[axis=y]");
        place(11,Y,4,"spruce_slab[type=top,waterlogged=true]");
      }
      for(int x=-5;x<=28;x++)for(int z=-8;z<=8;z++)for(int y=Y-8;y<=Y+5;y++)
        baseline.put(at(x,y,z),at(x,y,z).getBlockData());
      settings=method(target,"state",player);
      set(settings,"world",w.getUID());set(settings,"width",t.width);set(settings,"auto",t.initialAuto);
      set(settings,"curve",true);set(settings,"terraform",true);
      @SuppressWarnings("unchecked") var points=(List<Object>)field(settings,"points");
      var type=Class.forName("io.github.bytethedragons.terraintrail.Route$P",true,target.getClass().getClassLoader());
      var c=type.getDeclaredConstructor(int.class,int.class,int.class);c.setAccessible(true);
      var marker=target.getClass().getDeclaredMethod("surfaceMarker",Block.class);marker.setAccessible(true);
      for(int x:new int[]{0,10,22}){
        int guide=t.fluid==Material.AIR&&x==10?Y+1:t.fluid!=Material.AIR&&!t.nearOnly&&x==10?Y-t.depth:Y;
        Block y=(Block)marker.invoke(null,at(x,guide,0));
        yes(y.getY()==Y,"marker resolves top fluid level or ground below plant: "+y);
        points.add(c.newInstance(X+x,y.getY(),Z));
      }
      target.getCommand("terraintrail").execute(player,"terraintrail",new String[0]);later(this::preview,3);
    }
    void preview()throws Exception{
      if(field(settings,"prepared")==null&&polls++<180&&field(settings,"failure")==null){later(this::preview,3);return;}
      var soil=field(settings,"prepared");yes(soil!=null,"successful preview "+dialogs);
      if(!t.initialAuto)yes((boolean)field(settings,"auto"),"liquid fallback");
      var steps=(List<?>)method(soil,"steps");yes(steps.size()==23,"no X/Z detour: "+steps.size());
      for(int i=0;i<steps.size();i++){
        var p=method(steps.get(i),"p");
        yes((int)method(p,"x")==X+i&&(int)method(p,"y")==Y&&(int)method(p,"z")==Z,"flat exact path through obstacle "+p);
      }
      Object[] themes=Class.forName("io.github.bytethedragons.terraintrail.TerrainTrail$Theme",true,target.getClass().getClassLoader()).getEnumConstants();
      Object theme=Arrays.stream(themes).filter(a->((Enum<?>)a).name().equals(t.theme)).findFirst().orElseThrow();
      var plan=method(target,"materialize",soil,theme,t.width);
      var entries=(List<?>)method(plan,"changes");int replaced=0, foliage=0, resistant=0;
      for(var e:entries){
        var p=method(e,"pos");int x=(int)method(p,"x")-X,y=(int)method(p,"y"),z=(int)method(p,"z")-Z;
        var old=(BlockData)method(e,"old");var next=(BlockData)method(e,"next");planned.put(at(x,y,z),next);
        if(t.fluid!=Material.AIR&&old.getMaterial()==t.fluid){
          replaced++;yes(Math.abs(z)<=t.width/2&&next.getMaterial().isSolid(),"only finite fluid footprint is replaced");
          if(t.fluid==Material.LAVA)yes(!next.getMaterial().isBurnable()&&next.getMaterial().isOccluding(),"solid fire-resistant liquid fill");
        }
        if(t.fluid==Material.AIR&&y>Y&&!old.getMaterial().isAir()){
          foliage++;yes(Math.abs(z)<=1&&next.getMaterial().isAir(),"removes only foliage in passage");
          yes(old.getMaterial()!=Material.OAK_LOG,"trunk not touched");
        }
        if(t.fluid==Material.LAVA&&x>=8&&x<=13&&Math.abs(z)<=1&&y==Y){
          resistant++;yes(!next.getMaterial().isBurnable(),"nonflammable walking surface near lava");
        }
      }
      if(t.fluid!=Material.AIR&&!t.nearOnly)yes(replaced==8*t.depth*t.width,"every affected pool cell replaced: "+replaced);
      if(t.nearOnly)yes(replaced==0,"neighbour pool kept");
      if(t.fluid==Material.AIR)yes(foliage>55,"all four plant types cleared");
      if(t.fluid==Material.LAVA)yes(resistant>=6,"heat tested");
      for(var e:baseline.entrySet())yes(e.getValue().equals(e.getKey().getBlockData()),"preview is read-only");
      method(target,"build",player,settings,theme);later(this::built,12);
    }
    void built()throws Exception{
      yes(field(target,"job")==null,"finished");
      for(var e:baseline.entrySet()){
        BlockData expected=planned.getOrDefault(e.getKey(),e.getValue());
        yes(expected.equals(e.getKey().getBlockData()),"actual build and unchanged surroundings "+e.getKey());
      }
      target.getCommand("terraintrail").execute(player,"terraintrail",new String[]{"undo"});later(this::restored,14);
    }
    void restored()throws Exception{
      yes(field(target,"job")==null&&field(target,"pendingUndo")==null,"finished undo");
      for(var e:baseline.entrySet())yes(e.getValue().equals(e.getKey().getBlockData()),"exact fluid/vegetation undo "+e.getKey());
      total+=baseline.size();finished++;
      getLogger().info("LIQUID_CASE_OK "+t.name+", "+planned.size()+" edited blocks, "+baseline.size()+" exact undo positions");
      later(this::next,2);
    }
}
