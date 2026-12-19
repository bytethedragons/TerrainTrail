package io.github.bytethedragons.terraintrail;

import java.util.*;
import java.nio.file.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.Slab;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public final class TerrainTrail extends JavaPlugin implements Listener, TabCompleter {
    private static final String PERM="terraintrail.build";
    private static final int[] THEME_SLOTS={0,1,2,3,4,5,6,7,9,10,11,12,13,14,15,16,18,19,20,21,22,23,24,25,27,28,29,30,31,32};
    private static final int MENU_SIZE=45, TRACE=37, WIDTH=38, TERRAIN=39, RELIEF=40, PREVIEW=42, CONFIRM=43;
    static Theme themeAt(int slot){
        for(int i=0;i<THEME_SLOTS.length;i++)if(THEME_SLOTS[i]==slot)return Theme.values()[i];
        return null;
    }
    private static final String[] CMDS={"wand","menu","points","remove","clear","undo","redo"};
    private final Map<UUID,Sel> players=new HashMap<>();
    private final Map<TrailHistory.Key,TrailHistory.Stack> history=new LinkedHashMap<>();
    private TrailHistory historyStore;
    private NamespacedKey wand;
    private Job job;
    private Job pendingUndo;
    private long clock;
    record ChunkLease(UUID world,long key) {}
    final Map<ChunkLease,Integer> chunkLeases=new HashMap<>();
    final Map<UUID,Survey> surveys=new HashMap<>();
    final class Survey {
        final World world;final List<Route.P> points;final Iterator<Long> pending;
        final Sel sel;final int rev;
        final Map<Long,ChunkSnapshot> snapshots=new HashMap<>();
        final Set<Long> tickets=new HashSet<>();
        long expires;
        Survey(World w,Sel s,List<Route.P> p,Set<Long> wanted){
            world=w;sel=s;rev=s.revision;points=p;pending=wanted.iterator();expires=clock+1800;
        }
    }
    private void hold(World w,long k){
        if(chunkLeases.merge(new ChunkLease(w.getUID(),k),1,Integer::sum)==1)
            w.addPluginChunkTicket((int)(k>>32),(int)k,this);
    }
    private void drop(World w,long k){
        var key=new ChunkLease(w.getUID(),k);
        if(chunkLeases.computeIfPresent(key,(id,n)->n<=1?null:n-1)==null)
            w.removePluginChunkTicket((int)(k>>32),(int)k,this);
    }
    private void releaseSurvey(Survey survey){
        for(long k:survey.tickets)drop(survey.world,k);
        survey.tickets.clear();
    }
    private void clearSurvey(UUID id){
        var old=surveys.remove(id);
        if(old!=null)releaseSurvey(old);
    }
    private int terra,limit,batch;
    private boolean direct;
    static final class Sel {
        UUID world; final ArrayList<Route.P> points=new ArrayList<>();
        boolean auto=true,curve=true,terraform=true,computing; int width=3,revision;
        TrailProfile profile=TrailProfile.MIXED;
        AutoTrail.Layout layout; String failure;
        long until, nextHint; Soil prepared; Theme chosen;
        void changed(){revision++; prepared=null; chosen=null;layout=null;computing=false;failure=null;until=0;}
    }
    static final class Menu implements InventoryHolder {
        final UUID owner; final int revision; Inventory inventory;
        Menu(UUID id,int r){owner=id; revision=r;}
        public Inventory getInventory(){return inventory;}
    }
    record Pos(int x,int y,int z) {
        Block block(World w){return w.getBlockAt(x,y,z);}
        String fmt(){return x+", "+y+", "+z;}
    }
    record Cell(Pos pos,int dx,int dz,int lateral,boolean paved,boolean half) {
        Cell(Pos pos,int dx,int dz,int lateral){this(pos,dx,dz,lateral,false,false);}
    }
    record Soil(World w,List<Route.Step> steps,Map<Long,Cell> floor,List<Entry> terrain,int cuts,int fills,TrailProfile profile) {}
    record Entry(Pos pos,BlockData old,BlockData next) {}
    record Plan(World w,List<Entry> changes,List<Pos> trace,int cuts,int fills,int steps,int slabs,String title) {}
    enum Theme {
        CASTLE("Medieval Stronghold",Material.STONE_BRICKS,Material.CRACKED_STONE_BRICKS,Material.MOSSY_STONE_BRICKS,Material.STONE_BRICK_STAIRS,Material.MOSSY_STONE_BRICK_STAIRS,Material.COBBLESTONE),
        ALPINE("Alpine Flagstones",Material.ANDESITE,Material.POLISHED_ANDESITE,Material.COBBLESTONE,Material.ANDESITE_STAIRS,Material.POLISHED_ANDESITE_STAIRS,Material.COBBLESTONE),
        DARK("Dark Slate",Material.DEEPSLATE_TILES,Material.CRACKED_DEEPSLATE_TILES,Material.COBBLED_DEEPSLATE,Material.DEEPSLATE_TILE_STAIRS,Material.COBBLED_DEEPSLATE_STAIRS,Material.COBBLED_DEEPSLATE),
        TUFF("Old Tuff Road",Material.TUFF_BRICKS,Material.POLISHED_TUFF,Material.TUFF,Material.TUFF_BRICK_STAIRS,Material.TUFF_STAIRS,Material.TUFF),
        FOREST("Woodland Trail",Material.COARSE_DIRT,Material.ROOTED_DIRT,Material.MOSS_BLOCK,Material.COBBLESTONE_STAIRS,Material.MOSSY_COBBLESTONE_STAIRS,Material.COBBLESTONE),
        RED("Sandstone Cliffs",Material.RED_SANDSTONE,Material.CUT_RED_SANDSTONE,Material.SMOOTH_RED_SANDSTONE,Material.RED_SANDSTONE_STAIRS,Material.SMOOTH_RED_SANDSTONE_STAIRS,Material.RED_SANDSTONE),
        VILLAGE("Village Street",Material.COBBLESTONE,Material.ANDESITE,Material.MOSSY_COBBLESTONE,Material.COBBLESTONE_STAIRS,Material.MOSSY_COBBLESTONE_STAIRS,Material.COBBLESTONE),
        ROYAL("Royal Causeway",Material.POLISHED_ANDESITE,Material.SMOOTH_STONE,Material.POLISHED_DEEPSLATE,Material.POLISHED_ANDESITE_STAIRS,Material.POLISHED_DEEPSLATE_STAIRS,Material.STONE_BRICKS),
        WAGON("Cart Track",Material.COARSE_DIRT,Material.DIRT_PATH,Material.ROOTED_DIRT,Material.COBBLESTONE_STAIRS,Material.ANDESITE_STAIRS,Material.COBBLESTONE),
        TOWPATH("Towpath",Material.GRAVEL,Material.PACKED_MUD,Material.ANDESITE,Material.ANDESITE_STAIRS,Material.STONE_STAIRS,Material.COBBLESTONE),
        ROMAN("Ancient Road",Material.TUFF_BRICKS,Material.POLISHED_TUFF,Material.DEEPSLATE_BRICKS,Material.TUFF_BRICK_STAIRS,Material.DEEPSLATE_BRICK_STAIRS,Material.TUFF_BRICKS),
        GARDEN("Garden Walk",Material.MUD_BRICKS,Material.POLISHED_GRANITE,Material.MOSS_BLOCK,Material.MUD_BRICK_STAIRS,Material.POLISHED_GRANITE_STAIRS,Material.PACKED_MUD),
        PASS("Mountain Pass",Material.GRANITE,Material.DIORITE,Material.POLISHED_GRANITE,Material.GRANITE_STAIRS,Material.POLISHED_GRANITE_STAIRS,Material.GRANITE),
        HARBOR("Timber Quay",Material.SPRUCE_PLANKS,Material.OAK_PLANKS,Material.DARK_OAK_PLANKS,Material.SPRUCE_STAIRS,Material.DARK_OAK_STAIRS,Material.COBBLESTONE),
        ABBEY("Abbey Forecourt",Material.POLISHED_DIORITE,Material.CALCITE,Material.POLISHED_ANDESITE,Material.POLISHED_DIORITE_STAIRS,Material.POLISHED_ANDESITE_STAIRS,Material.DIORITE),
        BRICKLANE("Brick Lane",Material.BRICKS,Material.MUD_BRICKS,Material.GRANITE,Material.BRICK_STAIRS,Material.MUD_BRICK_STAIRS,Material.GRANITE),
        RAMPART("Rampart Walk",Material.STONE_BRICKS,Material.SMOOTH_STONE,Material.CRACKED_STONE_BRICKS,Material.STONE_BRICK_STAIRS,Material.MOSSY_STONE_BRICK_STAIRS,Material.COBBLESTONE),
        FIELDWALL("Country Stonewalls",Material.PACKED_MUD,Material.COARSE_DIRT,Material.COBBLESTONE,Material.COBBLESTONE_STAIRS,Material.MOSSY_COBBLESTONE_STAIRS,Material.COBBLESTONE),
        CLOISTER("Cloister Walk",Material.POLISHED_DIORITE,Material.SMOOTH_STONE,Material.CALCITE,Material.POLISHED_DIORITE_STAIRS,Material.SMOOTH_QUARTZ_STAIRS,Material.DIORITE),
        BASALTWALL("Gorge Path",Material.POLISHED_BLACKSTONE,Material.BASALT,Material.DEEPSLATE_TILES,Material.POLISHED_BLACKSTONE_STAIRS,Material.DEEPSLATE_TILE_STAIRS,Material.COBBLED_DEEPSLATE),
        CALCRAMP("Limestone Ramp",Material.SMOOTH_SANDSTONE,Material.CUT_SANDSTONE,Material.SANDSTONE,Material.SMOOTH_SANDSTONE_STAIRS,Material.SANDSTONE_STAIRS,Material.SANDSTONE),
        LOOKOUT("Lookout Ascent",Material.POLISHED_ANDESITE,Material.STONE,Material.TUFF_BRICKS,Material.POLISHED_ANDESITE_STAIRS,Material.TUFF_BRICK_STAIRS,Material.COBBLESTONE),
        MILL("Mill Ramp",Material.SPRUCE_PLANKS,Material.OAK_PLANKS,Material.DARK_OAK_PLANKS,Material.SPRUCE_STAIRS,Material.DARK_OAK_STAIRS,Material.COBBLESTONE),
        BATH("Bathhouse Walk",Material.SMOOTH_QUARTZ,Material.QUARTZ_BRICKS,Material.POLISHED_GRANITE,Material.SMOOTH_QUARTZ_STAIRS,Material.POLISHED_GRANITE_STAIRS,Material.SANDSTONE),
        FERNS("Fern Border",Material.ROOTED_DIRT,Material.COARSE_DIRT,Material.MOSS_BLOCK,Material.MOSSY_COBBLESTONE_STAIRS,Material.COBBLESTONE_STAIRS,Material.COBBLESTONE),
        ORCHARD("Orchard in Bloom",Material.PACKED_MUD,Material.DIRT_PATH,Material.MOSS_BLOCK,Material.MUD_BRICK_STAIRS,Material.MOSSY_COBBLESTONE_STAIRS,Material.PACKED_MUD),
        HEATHER("Heather Trail",Material.COARSE_DIRT,Material.PODZOL,Material.TUFF,Material.TUFF_STAIRS,Material.ANDESITE_STAIRS,Material.TUFF),
        HEDGES("Hedge Garden",Material.MUD_BRICKS,Material.PACKED_MUD,Material.POLISHED_GRANITE,Material.MUD_BRICK_STAIRS,Material.GRANITE_STAIRS,Material.PACKED_MUD),
        BLUEWAY("Blueflower Walk",Material.ANDESITE,Material.DIORITE,Material.MOSS_BLOCK,Material.ANDESITE_STAIRS,Material.POLISHED_DIORITE_STAIRS,Material.COBBLESTONE),
        ROMANCE("Flower Promenade",Material.BRICKS,Material.POLISHED_GRANITE,Material.PACKED_MUD,Material.BRICK_STAIRS,Material.POLISHED_GRANITE_STAIRS,Material.GRANITE);
        final String title; final Material a,b,edge,s,t,fill;
        Theme(String title,Material a,Material b,Material edge,Material s,Material t,Material fill){
            this.title=title;this.a=a;this.b=b;this.edge=edge;this.s=s;this.t=t;this.fill=fill;
        }
        // Deterministic patches at different scales, not a straight band of moss.
        private static double field(Pos p){
            return Math.sin(p.x()*.39+p.z()*.21)+.58*Math.sin(p.x()*.16-p.z()*.48+1.6)+.25*Math.cos(p.x()*.93+p.z()*.75);
        }
        String caption(){
            return switch(this){
                case VILLAGE -> "Uneven cobbles with patches of moss.";
                case ROYAL -> "Light flagstones with a continuous dark border.";
                case WAGON -> "Two wheel tracks divided by a grassy strip.";
                case TOWPATH -> "Gravel and packed earth with andesite edging.";
                case ROMAN -> "Tuff paving with dark crossbands.";
                case GARDEN -> "Mud brick with moss and granite edges.";
                case PASS -> "Rough granite, diorite accents and granite stairs.";
                case HARBOR -> "Light and dark planks on stone supports.";
                case ABBEY -> "Pale stone checkerboard with andesite edging.";
                case BRICKLANE -> "Red brick, mud brick courses and granite trim.";
                case RAMPART -> "Gray paving framed by low dressed-stone walls.";
                case FIELDWALL -> "Packed earth between low mossy walls.";
                case CLOISTER -> "Pale paving with low diorite walls.";
                case BASALTWALL -> "Dark stone with low blackstone walls.";
                case CALCRAMP -> "Sandstone slabs soften the level changes.";
                case LOOKOUT -> "Andesite slabs with parapets where the ground supports them.";
                case MILL -> "Spruce slabs and short railings.";
                case BATH -> "Quartz and granite with landings and half steps.";
                case FERNS -> "Ferns and low foliage at the shaded edges.";
                case ORCHARD -> "Flowering azaleas and daisies along the edge.";
                case HEATHER -> "Purple flowers and spaced clumps of low foliage.";
                case HEDGES -> "Trimmed hedges interrupted by openings.";
                case BLUEWAY -> "Groups of blue flowers between the stones.";
                case ROMANCE -> "Low brick walls alternating with foliage and flowers.";
                default -> "Surface: "+a.name().toLowerCase(Locale.ROOT).replace('_',' ');
            };
        }
        private static Material slabVariant(Material m){
            String name=m.name();
            if(name.endsWith("_STAIRS"))name=name.substring(0,name.length()-7);
            else if(name.endsWith("_PLANKS"))name=name.substring(0,name.length()-7);
            else if(m==Material.BRICKS)name="BRICK";
            else if(m==Material.QUARTZ_BLOCK)name="QUARTZ";
            else if(name.endsWith("_BRICKS")||name.endsWith("_TILES"))name=name.substring(0,name.length()-1);
            return Material.getMaterial(name+"_SLAB");
        }
        BlockData tread(Cell c,int width,TrailProfile profile,BlockData before){
            BlockData regular=surface(c,width,profile.useStairs()&&!c.half(),before);
            if(regular instanceof Stairs)return regular;
            Material slab=slabVariant(regular.getMaterial());
            boolean accent=profile==TrailProfile.MIXED&&width>1&&c.lateral()>=width/2
                &&slab!=null&&Math.floorMod(c.pos().x()+2*c.pos().z(),5)<2;
            if(profile!=TrailProfile.SLABS&&!c.half()&&!accent)return regular;
            if(slab==null){
                int patch=Math.floorMod(c.pos().x()*31+c.pos().z()*17,7);
                slab=slabVariant(patch<2?t:s);
            }
            if(slab==null)slab=Material.STONE_BRICK_SLAB;
            Slab data=(Slab)slab.createBlockData();
            data.setType(c.half()?Slab.Type.BOTTOM:Slab.Type.TOP);
            return data;
        }
        BlockData surface(Cell c,int width,boolean stairs,BlockData before){
            Pos p=c.pos(); int h=Math.floorMod(p.x()*73471^p.z()*52837^p.y()*14321,100);
            if(stairs && (c.dx()!=0||c.dz()!=0)){
                Stairs data=(Stairs)(h<21?t:s).createBlockData();
                data.setFacing(c.dx()>0?BlockFace.EAST:c.dx()<0?BlockFace.WEST:c.dz()>0?BlockFace.SOUTH:BlockFace.NORTH);
                return data;
            }
            boolean border=width>1 && c.lateral()>=width/2;
            if(this==FOREST){
                double patch=field(p);
                Material m=before.getMaterial();
                if(border && patch>0.15 && (m==Material.GRASS_BLOCK||m==Material.MOSS_BLOCK||m==Material.PODZOL||m==Material.PALE_MOSS_BLOCK))return before;
                if(border && patch<-.79)return edge.createBlockData();
                if(patch>.69)return Material.ROOTED_DIRT.createBlockData();
                if(patch<-.38)return Material.DIRT_PATH.createBlockData();
                return a.createBlockData();
            }
            double patch=field(p);
            int joint=Math.floorMod(p.x()+p.z(),7);
            return switch(this){
                case VILLAGE -> (patch<-.68&&border?edge:patch>.50||h<8?b:a).createBlockData();
                case ROYAL -> (border?edge:Math.floorMod(p.x()+2*p.z(),8)<2?b:a).createBlockData();
                case WAGON -> {
                    if(width>1&&c.lateral()==0){
                        Material old=before.getMaterial();
                        yield old==Material.GRASS_BLOCK||old==Material.PODZOL?before:Material.GRASS_BLOCK.createBlockData();
                    }
                    yield (border&&patch<-.56?edge:patch>.06?b:a).createBlockData();
                }
                case TOWPATH -> (border&&(patch<-.43||h<18)?edge:patch>.20?b:a).createBlockData();
                case ROMAN -> (joint==0||border&&joint==1?edge:patch>.37?b:a).createBlockData();
                case GARDEN -> (border?(joint<=1?b:edge):joint==0?b:a).createBlockData();
                case PASS -> (border&&patch<-.43?edge:patch>.52?b:a).createBlockData();
                case HARBOR -> (border?edge:Math.floorMod(p.x()+p.z(),9)<=1?b:a).createBlockData();
                case ABBEY -> (border?edge:((Math.floorDiv(p.x(),2)+Math.floorDiv(p.z(),2))&1)==0?b:a).createBlockData();
                case BRICKLANE -> (border&&joint<=4?edge:Math.floorMod(p.z(),5)==0?b:a).createBlockData();
                case RAMPART,CLOISTER,BASALTWALL -> (border?edge:joint<=1?b:a).createBlockData();
                case FIELDWALL,FERNS,ORCHARD,HEATHER,BLUEWAY -> (border&&patch<-.7?edge:patch>.20?b:a).createBlockData();
                case CALCRAMP,BATH -> (border?edge:joint==0?b:a).createBlockData();
                case LOOKOUT,MILL -> (border?edge:joint<=1?b:a).createBlockData();
                case HEDGES,ROMANCE -> (border&&joint%3!=0?edge:joint==0?b:a).createBlockData();
                default -> (border&&h<68?edge:h<19?b:a).createBlockData();
            };
        }
    }
    static final Set<String> NAT=Set.of("STONE","DEEPSLATE","COBBLESTONE","COBBLED_DEEPSLATE","TUFF","CALCITE","ANDESITE","DIORITE","GRANITE","DIRT","GRASS_BLOCK","COARSE_DIRT","ROOTED_DIRT","PODZOL","MYCELIUM","MUD","CLAY","GRAVEL","SAND","RED_SAND","SANDSTONE","RED_SANDSTONE","MOSS_BLOCK","PALE_MOSS_BLOCK","SNOW_BLOCK","DIRT_PATH","INFESTED_STONE","FARMLAND");
    static final Set<String> CLEAR=Set.of("SHORT_GRASS","TALL_GRASS","FERN","LARGE_FERN","DEAD_BUSH","SNOW","MOSS_CARPET","PALE_MOSS_CARPET","LEAF_LITTER","SHORT_DRY_GRASS","TALL_DRY_GRASS","WHEAT","POTATOES","CARROTS","BEETROOTS");
    static boolean clearable(Material material){
        return CLEAR.contains(material.name())||Tag.LEAVES.isTagged(material)||Tag.SMALL_FLOWERS.isTagged(material)||
                switch(material){
                    case SUNFLOWER,LILAC,ROSE_BUSH,PEONY,PITCHER_PLANT,PINK_PETALS,WILDFLOWERS,AZALEA,FLOWERING_AZALEA,FIREFLY_BUSH,BUSH,VINE,GLOW_LICHEN -> true;
                    default -> false;
                };
    }
    private static final int[][] ADJ={{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    @Override public void onEnable(){
        wand=new NamespacedKey(this,"wand");saveDefaultConfig();
        historyStore=new TrailHistory(getDataFolder().toPath());
        terra=Math.clamp(getConfig().getInt("grading-limit",5),1,8);
        limit=Math.clamp(getConfig().getInt("max-changes",10000),500,18000);
        batch=Math.clamp(getConfig().getInt("blocks-per-tick",220),25,1000);
        direct=getConfig().getBoolean("build-on-style-click",true);
        Objects.requireNonNull(getCommand("terraintrail")).setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this,this);
        if(getConfig().getBoolean("check-for-updates",true))new UpdateChecker(this).start();
        getServer().getScheduler().runTaskTimer(this,this::tick,1,1);
    }
    @Override public void onDisable(){if(job!=null)rollback(job);if(pendingUndo!=null){release(pendingUndo);pendingUndo=null;}surveys.values().forEach(this::releaseSurvey);surveys.clear();players.forEach(this::savePoints);}
    static void msg(Player p,String s){p.sendMessage(Component.text(s, NamedTextColor.GOLD));}
    static void err(Player p,String s){p.sendMessage(Component.text(s, NamedTextColor.RED));}
    private Path pointFile(UUID id){return getDataFolder().toPath().resolve("points").resolve(id+".txt");}
    private void savePoints(UUID id,Sel s){
        if(s==null||s.revision==0)return;
        try{
            Path file=pointFile(id);Files.createDirectories(file.getParent());
            List<String> rows=new ArrayList<>();
            if(!s.points.isEmpty()){
                rows.add(s.world.toString());
                for(Route.P a:s.points)rows.add(a.x()+" "+a.y()+" "+a.z());
            }
            Path tmp=file.resolveSibling(file.getFileName()+".tmp");
            Files.write(tmp,rows);
            try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException e){Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING);}
        }catch(Exception e){getLogger().warning("Could not save the selected waypoints. "+e);}
    }
    private Sel restore(UUID id){
        Sel s=new Sel();Path file=pointFile(id);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))return s;
        try{
            if(Files.size(file)>4096)throw bad("Waypoint file is too large");
            var rows=Files.readAllLines(file);
            if(rows.isEmpty())return s;
            if(rows.size()>49||rows.size()<2)throw bad("Invalid waypoint count");
            String name=rows.getFirst();
            s.world=name.contains(":")?Objects.requireNonNull(Bukkit.getWorld(NamespacedKey.fromString(name))).getUID():UUID.fromString(name);
            for(String row:rows.subList(1,rows.size())){
                String[] a=row.split(" ");int x=Integer.parseInt(a[0]),y=Integer.parseInt(a[1]),z=Integer.parseInt(a[2]);
                if(Math.abs((long)x)>30000000||Math.abs((long)z)>30000000||Math.abs((long)y)>4096)throw bad("Waypoint is out of bounds");
                s.points.add(new Route.P(x,y,z));
            }
        }catch(Exception ex){getLogger().warning("Could not restore the selection. "+ex);return new Sel();}
        return s;
    }
    Sel state(Player p){return players.computeIfAbsent(p.getUniqueId(),this::restore);}
    ItemStack item(Material m,String name,String... lines){
        ItemStack out=new ItemStack(m);ItemMeta im=out.getItemMeta();
        im.displayName(Component.text(name,NamedTextColor.GOLD));
        im.lore(Arrays.stream(lines).map(x->Component.text(x,NamedTextColor.GRAY)).toList());
        out.setItemMeta(im);return out;
    }
    boolean isWand(ItemStack s){
        return s!=null && s.getType()==Material.GOLDEN_PICKAXE && s.hasItemMeta()
                && s.getItemMeta().getPersistentDataContainer().has(wand,PersistentDataType.BYTE);
    }
    private ItemStack newWand(){
        ItemStack tool=item(Material.GOLDEN_PICKAXE,"TerrainTrail Wand",
                "Right-click to mark a waypoint up to 64 blocks away.",
                "Left-click a block to remove the last waypoint.",
                "Use /terraintrail to preview the route and choose a style.");
        ItemMeta m=tool.getItemMeta();m.setUnbreakable(true);
        m.getPersistentDataContainer().set(wand,PersistentDataType.BYTE,(byte)1);
        tool.setItemMeta(m);
        return tool;
    }
    private void equip(Player p){
        PlayerInventory inv=p.getInventory();
        ItemStack held=inv.getItemInMainHand();
        if(!isWand(held)){
            // A tagged tool may already be buried in storage, even with no free slots.
            ItemStack[] slots=inv.getStorageContents();
            int stored=-1,empty=-1;
            for(int i=0;i<slots.length;i++){
                if(isWand(slots[i])){stored=i;break;}
                if(empty<0&&(slots[i]==null||slots[i].getType().isAir()))empty=i;
            }
            ItemStack old=held.getType().isAir()?null:held.clone();
            if(stored>=0){
                ItemStack tool=slots[stored].clone();
                inv.setItem(stored,old);
                inv.setItemInMainHand(tool);
            }else if(isWand(inv.getItemInOffHand())){
                ItemStack tool=inv.getItemInOffHand().clone();
                inv.setItemInOffHand(old);
                inv.setItemInMainHand(tool);
            }else{
                if(old!=null&&empty<0)throw bad("Free one inventory slot for the item in your hand, then run /terraintrail wand again.");
                ItemStack tool=newWand();
                if(old!=null)inv.setItem(empty,old);
                inv.setItemInMainHand(tool);
            }
        }
        msg(p,"TerrainTrail Wand equipped. Right-click two spots on the ground, then run /terraintrail.");
    }
    @Override public boolean onCommand(CommandSender who,Command c,String label,String[] args){
        if(!(who instanceof Player p)){who.sendMessage("Run this command in game.");return true;}
        if(!p.hasPermission(PERM)){err(p,"You do not have permission: "+PERM+".");return true;}
        Sel s=state(p);
        try {
            switch(args.length==0?"menu":args[0].toLowerCase(Locale.ROOT)){
                case "wand" -> equip(p);
                case "points" -> {
                    if(s.points.isEmpty())msg(p,"No waypoints yet. Get the wand with /terraintrail wand.");
                    for(int i=0;i<s.points.size();i++){Route.P a=s.points.get(i);
                        msg(p,(i+1)+" : "+a.x()+", "+a.y()+", "+a.z());
                        if(p.getWorld().getUID().equals(s.world))p.spawnParticle(Particle.END_ROD,a.x()+.5,a.y()+1.2,a.z()+.5,6,.12,.20,.12,.01);
                    }
                }
                case "remove" -> remove(p,s);
                case "clear" -> {s.points.clear();s.world=null;s.changed();msg(p,"Selection cleared.");}
                case "undo" -> {
                    if(args.length>2||args.length==2&&!args[1].equalsIgnoreCase("safe"))
                        throw bad("Use /terraintrail undo or /terraintrail undo safe.");
                    undo(p,args.length==2);
                }
                case "redo" -> {
                    if(args.length!=1)throw bad("Use /terraintrail redo.");
                    replay(p,false,true);
                }
                case "menu" -> {
                    if(s.auto&&!s.computing&&(s.failure!=null||s.until<clock))s.changed();
                    open(p,s);
                }
                default -> msg(p,"/terraintrail [wand | menu | points | remove | clear | undo | redo]");
            }
        } catch(IllegalArgumentException ex){err(p,ex.getMessage());}
        return true;
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){
        if(!s.hasPermission(PERM))return List.of();
        if(args.length==2&&args[0].equalsIgnoreCase("undo")&&"safe".startsWith(args[1].toLowerCase(Locale.ROOT)))return List.of("safe");
        if(args.length!=1)return List.of();
        return Arrays.stream(CMDS).filter(x->x.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
    }
    void remove(Player p,Sel s){
        if(s.points.isEmpty()){msg(p,"There are no waypoints to remove.");return;}
        s.points.removeLast(); if(s.points.isEmpty())s.world=null;s.changed();
        msg(p,"Last waypoint removed. "+s.points.size()+" waypoint(s) left.");
    }
    @EventHandler(priority=EventPriority.LOW,ignoreCancelled=false)
    public void wand(PlayerInteractEvent e){
        if(e.getHand()!=EquipmentSlot.HAND||e.getMaterial()!=Material.GOLDEN_PICKAXE)return;
        Action action=e.getAction();
        if(action!=Action.RIGHT_CLICK_BLOCK&&action!=Action.RIGHT_CLICK_AIR&&action!=Action.LEFT_CLICK_BLOCK)return;
        Player p=e.getPlayer();
        if(!p.hasPermission(PERM))return;
        Sel s=state(p);
        if(!isWand(e.getItem())){
            if(action!=Action.LEFT_CLICK_BLOCK&&clock>=s.nextHint){
                s.nextHint=clock+100;
                if(Arrays.stream(p.getInventory().getStorageContents()).anyMatch(this::isWand)||isWand(p.getInventory().getItemInOffHand()))
                    p.sendActionBar(Component.text("Regular pickaxe • Run /terraintrail wand to equip the trail tool.",NamedTextColor.YELLOW));
            }
            return;
        }
        // Paper denies block use by default for an air click. Respect denied item use as well as denied real blocks.
        boolean blocked=e.useItemInHand()==Event.Result.DENY ||
                (action!=Action.RIGHT_CLICK_AIR&&e.useInteractedBlock()==Event.Result.DENY);
        e.setCancelled(true);
        if(blocked){
            p.sendActionBar(Component.text("You cannot interact with this block.",NamedTextColor.RED));return;
        }
        if(action==Action.LEFT_CLICK_BLOCK){remove(p,s);return;}
        Block b=e.getClickedBlock();
        if(action==Action.RIGHT_CLICK_AIR){
            Location eye=p.getEyeLocation();
            var hit=p.getWorld().rayTraceBlocks(eye,eye.getDirection(),64,FluidCollisionMode.ALWAYS,true);
            b=hit==null?null:hit.getHitBlock();
        }
        if(b==null){p.sendActionBar(Component.text("Aim at the ground within 64 blocks.",NamedTextColor.YELLOW));return;}
        b=surfaceMarker(b);
        if(s.world!=null&&!b.getWorld().getUID().equals(s.world)){err(p,"Wrong world. Run /terraintrail clear or go back to your selection.");return;}
        if(s.points.size()>=48){err(p,"Limit: 48 waypoints per trail.");return;}
        Route.P v=new Route.P(b.getX(),b.getY(),b.getZ());
        if(s.points.stream().anyMatch(a->a.x()==v.x()&&a.z()==v.z())){err(p,"This column already has a waypoint.");return;}
        s.world=b.getWorld().getUID();s.points.add(v);s.changed();
        String confirmation="Point "+s.points.size()+" • "+v.x()+", "+v.y()+", "+v.z();
        msg(p,confirmation);
        p.sendActionBar(Component.text(confirmation+(s.points.size()>=2?"   /terraintrail":"   Aim at the next waypoint"),NamedTextColor.GREEN));
        p.spawnParticle(Particle.END_ROD,v.x()+.5,v.y()+1.1,v.z()+.5,8,.12,.15,.12,.02,null,true);
        mark(p,v,true);
    }
    static Block surfaceMarker(Block block){
        Block b=block;
        World world=b.getWorld();
        while(clearable(b.getType())&&b.getY()>world.getMinHeight())b=b.getRelative(BlockFace.DOWN);
        while(b.getY()+1<world.getMaxHeight()){
            Block up=b.getRelative(BlockFace.UP);
            if(up.getType()!=Material.WATER&&up.getType()!=Material.LAVA)break;
            b=up;
        }
        return b;
    }
    private void mark(Player p, Route.P v, boolean last){
        var color=new Particle.DustOptions(last?Color.fromRGB(255,182,32):Color.fromRGB(38,221,255),1.6f);
        p.spawnParticle(Particle.DUST,v.x()+.5,v.y()+1.32,v.z()+.5,6,.10,.18,.10,0,color,true);
    }
    private void markers(Player p,Sel s){
        if(s.points.isEmpty()||!p.getWorld().getUID().equals(s.world)||!isWand(p.getInventory().getItemInMainHand()))return;
        Location pos=p.getLocation();
        for(Route.P v:s.points){
            double dx=v.x()+.5-pos.getX(), dy=v.y()+1.3-pos.getY(), dz=v.z()+.5-pos.getZ();
            if(dx*dx+dy*dy+dz*dz<=75*75)mark(p,v,v==s.points.getLast());
        }
    }
    @EventHandler(ignoreCancelled=true)
    public void breaking(BlockBreakEvent e){
        if(isWand(e.getPlayer().getInventory().getItemInMainHand())&&e.getPlayer().hasPermission(PERM))e.setCancelled(true);
    }
    @EventHandler public void quit(PlayerQuitEvent e){
        UUID id=e.getPlayer().getUniqueId();
        clearSurvey(id);savePoints(id,players.remove(id));
    }
    static IllegalArgumentException bad(String s){return new IllegalArgumentException(s);}
    private static long key(int x,int z){return ((long)x<<32)^(z&0xffffffffL);}
    private static boolean natural(Block b){return NAT.contains(b.getType().name());}
    private static boolean clean(Block b){return b.getType().isAir()||clearable(b.getType());}
    private static boolean fluid(Block b){return b.isLiquid()||(b.getBlockData() instanceof org.bukkit.block.data.Waterlogged wl&&wl.isWaterlogged());}
    private static void loaded(World w,int x,int z){
        if(!w.isChunkLoaded(x>>4,z>>4))throw bad("Unloaded chunk at "+x+", "+z+". Move closer or split the trail into sections.");
        if(!w.getWorldBorder().isInside(new Location(w,x+.5,64,z+.5)))throw bad("The trail crosses the world border.");
    }
    private int supports(){return Math.clamp(2*terra+2,8,18);}
    private void calculate(Player p,Sel s){
        World world=p.getWorld();
        var points=List.copyOf(s.points);
        var wanted=Relief.requested(points);
        UUID id=p.getUniqueId();
        clearSurvey(id);
        if(surveys.size()>=4)throw bad("Several trails are already being calculated. Try again in a few seconds.");
        var survey=new Survey(world,s,points,wanted);
        surveys.put(id,survey);s.computing=true;
        surveyNext(p,survey);
    }
    private boolean current(Player p,Survey g){
        return isEnabled()&&surveys.get(p.getUniqueId())==g&&g.sel.revision==g.rev;
    }
    private void snapshot(Survey g,Chunk chunk,long k){
        if(chunk==null||!chunk.isLoaded())return;
        if(g.tickets.add(k))hold(g.world,k);
        g.snapshots.put(k,chunk.getChunkSnapshot(false,false,false,false));
    }
    private void surveyNext(Player p,Survey g){
        if(!current(p,g))return;
        var schedule=getServer().getScheduler();
        for(int i=0;i<5;i++){
            if(!g.pending.hasNext()){
                compute(p,g);return;
            }
            long k=g.pending.next();int cx=(int)(k>>32),cz=(int)k;
            if(g.world.isChunkLoaded(cx,cz)){
                snapshot(g,g.world.getChunkAt(cx,cz),k);
                continue;
            }
            g.world.getChunkAtAsync(cx,cz,false).whenComplete((chunk,error)->{
                if(!isEnabled())return;
                Runnable capture=()->{
                    if(!current(p,g))return;
                    if(error==null)snapshot(g,chunk,k);
                    schedule.runTask(this,()->surveyNext(p,g));
                };
                if(Bukkit.isPrimaryThread())capture.run();else schedule.runTask(this,capture);
            });
            return;
        }
        schedule.runTask(this,()->surveyNext(p,g));
    }
    private void compute(Player p,Survey survey){
        var world=survey.world;
        var s=survey.sel;
        var points=survey.points;
        int revision=survey.rev;
        var solver=Relief.captured(world,survey.snapshots,s.width,supports(),s.profile.useStairs(),s.curve).profile(s.profile);
        var schedule=getServer().getScheduler();
        schedule.runTaskAsynchronously(this,()->{
            AutoTrail.Layout layout=null;String error=null;
            try{layout=solver.plan(points);}
            catch(IllegalArgumentException ex){error=ex.getMessage();}
            catch(RuntimeException ex){
                getLogger().log(java.util.logging.Level.WARNING,"Trail calculation failed",ex);
                error="Calculation interrupted. Run /terraintrail again.";
            }
            AutoTrail.Layout result=layout;String problem=error;
            if(!isEnabled())return;
            schedule.runTask(this,()->{
                if(!current(p,survey))return;
                survey.snapshots.clear();
                s.computing=false;
                if(!p.isOnline()||!p.hasPermission(PERM)||!world.equals(p.getWorld())){clearSurvey(p.getUniqueId());return;}
                s.failure=problem;s.layout=result;
                if(s.failure==null){
                    try{
                        s.prepared=planSoil(world,s);s.until=clock+1200;
                        survey.expires=clock+1800;
                        var keep=new HashSet<Long>();
                        for(var tile:result.deck()){
                            var q=tile.p();
                            for(int x=(q.x()-9)>>4;x<=(q.x()+9)>>4;x++)for(int z=(q.z()-9)>>4;z<=(q.z()+9)>>4;z++)
                                keep.add(key(x,z));
                        }
                        survey.tickets.removeIf(k->{if(keep.contains(k))return false;drop(world,k);return true;});
                        int shifted=0;
                        for(int i=0;i<points.size();i++)if(!points.get(i).equals(result.anchors().get(i)))shifted++;
                        msg(p,"Auto • "+result.path().size()+" cells • "+shifted+" waypoint(s) adjusted • "+
                            s.prepared.cuts()+" blocks to clear • "+s.prepared.fills()+" to fill"+
                            (result.shelves()>0?" • Ledge: "+result.rock().size()+" support blocks":"")+
                            (result.missing()>0?" • width narrowed locally":"")+
                            (result.reroutes()>0?" • local detour to keep the route clear":"")+".");
                    }catch(IllegalArgumentException ex){s.failure=ex.getMessage();s.layout=null;}
                }
                if(s.failure!=null)clearSurvey(p.getUniqueId());
                if(p.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu m&&m.revision==revision&&m.owner.equals(p.getUniqueId()))
                    open(p,s);
                else if(s.failure!=null)err(p,s.failure);
            });
        });
    }
    private void open(Player p,Sel s){
        if(s.points.size()<2)throw bad("Place at least two waypoints using /terraintrail wand.");
        if(!p.getWorld().getUID().equals(s.world))throw bad("Return to the world where you marked the waypoints.");
        String warn=s.failure;
        if(s.prepared==null&&!s.computing&&warn==null)try{
            if(s.auto)calculate(p,s);
            else s.prepared=planSoil(p.getWorld(),s);
        }catch(IllegalArgumentException ex){
            warn=ex.getMessage();
            if(!s.auto&&(warn.startsWith("No usable natural ground")||warn.startsWith("No solid support")
                        ||warn.startsWith("The edge needs too much excavation")||warn.startsWith("Unloaded chunk")
                        ||warn.startsWith("Water or lava")||warn.startsWith("Liquid or waterlogged block"))){
                s.auto=true;s.changed();
                try{
                    calculate(p,s);warn=null;
                    msg(p,"Finding a route in Auto mode, with a ledge if needed.");
                }catch(IllegalArgumentException fail){warn=fail.getMessage();}
            }
        }
        if(s.prepared!=null){s.until=clock+1200;
            var g=surveys.get(p.getUniqueId());if(g!=null&&g.rev==s.revision)g.expires=clock+1800;}
        Menu m=new Menu(p.getUniqueId(),s.revision);m.inventory=getServer().createInventory(m,MENU_SIZE,Component.text("TerrainTrail • 30 styles"));
        Inventory i=m.inventory;
        for(int n=0;n<Theme.values().length;n++){
            Theme t=Theme.values()[n];i.setItem(THEME_SLOTS[n],item(t.a,t.title,t.caption(),
                s.computing?"Surveying the terrain…":direct?"Click to build":"Click to choose this style",
                s.computing?"The menu will refresh.":warn==null?"The particles show the route.":"Adjust the trail settings below first."));
        }
        i.setItem(TRACE,item(Material.COMPASS,"Alignment: "+(s.curve?"Curve":"Segments"),"Click to switch. Curves smooth the turns."));
        i.setItem(WIDTH,item(Material.OAK_SLAB,"Width: "+s.width+" block(s)","Click: 1 → 3 → 5."));
        i.setItem(TERRAIN,item(Material.GRASS_BLOCK,"Terrain • "+(s.auto?"Auto":s.terraform?"Grade":"Follow"),
            "Auto → Grade → Follow","Auto adjusts the grade and works around obstacles.",
            "Crosses water and lava and builds ledges along cliffs.","Support reach: "+supports()+" blocks down or 8 blocks to rock."));
        i.setItem(RELIEF,item(s.profile==TrailProfile.STAIRS?Material.STONE_BRICK_STAIRS:Material.STONE_BRICK_SLAB,
            "Vertical profile: "+s.profile.label,"Click: Slabs + stairs → Slabs only → Stairs only.",
            "Slabs smooth corners; stairs handle steeper climbs.","Width is maintained where the terrain allows."));
        if(s.computing)i.setItem(PREVIEW,item(Material.CLOCK,"Finding a route…","Checking slopes and obstacles."));
        else i.setItem(PREVIEW,item(warn==null?Material.SPYGLASS:Material.BARRIER,warn==null?"Inspect preview":"No clear route",
            warn==null?s.prepared.steps().size()+" cells • "+s.prepared.cuts()+" to clear • "+s.prepared.fills()+" to fill":warn,
            s.layout!=null&&s.layout.missing()>0?"Width narrowed around obstacles.":"Preview only. No blocks are changed.",
            "Close the menu to see the preview. Run /terraintrail to return."));
        if(!direct&&s.chosen!=null)i.setItem(CONFIRM,item(Material.LIME_DYE,"Build: "+s.chosen.title,"Click to build."));
        p.openInventory(i); if(warn!=null)err(p,warn);
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||!m.owner.equals(p.getUniqueId())||!p.hasPermission(PERM))return;
        if(e.getRawSlot()<0||e.getRawSlot()>=MENU_SIZE||!(e.isLeftClick()||e.isRightClick())||e.isShiftClick())return;
        int n=e.getRawSlot();
        Theme motif=themeAt(n);
        getServer().getScheduler().runTask(this,()->{
            if(!p.isOnline()||!p.hasPermission(PERM)||p.getOpenInventory().getTopInventory().getHolder()!=m)return;
            Sel s=state(p);if(s.revision!=m.revision)return;
            try {
                if((motif!=null||n==PREVIEW||n==CONFIRM)&&s.prepared==null)
                    throw bad(s.computing?"Trail calculation in progress.":s.failure!=null?s.failure:"Adjust the trail settings.");
                if(motif!=null){s.chosen=motif;if(direct)build(p,s,s.chosen);else open(p,s);}
                else if(n==CONFIRM&&!direct&&s.chosen!=null)build(p,s,s.chosen);
                else if(n==PREVIEW){p.closeInventory();if(s.prepared!=null)msg(p,"Preview active for one minute. Run /terraintrail to reopen the menu.");}
                else if(n>=TRACE&&n<=RELIEF){
                    switch(n){case TRACE->s.curve=!s.curve;case WIDTH->s.width=s.width==5?1:s.width+2;
                        case TERRAIN->{if(s.auto){s.auto=false;s.terraform=true;}else if(s.terraform)s.terraform=false;else s.auto=true;}
                        case RELIEF->s.profile=s.profile.next();}
                    s.changed();open(p,s);
                }
            }catch(IllegalArgumentException ex){err(p,ex.getMessage());}
        });
    }
    private static int ground(World w,int x,int guide,int z,int range){
        loaded(w,x,z);
        int lo=Math.max(w.getMinHeight()+1,guide-range), hi=Math.min(w.getMaxHeight()-4,guide+range);
        for(int d=0;d<=range;d++){
            int y=guide+d;
            if(y>=lo&&y<=hi&&natural(w.getBlockAt(x,y,z))&&clean(w.getBlockAt(x,y+1,z)))return y;
            y=guide-d;
            if(d>0&&y>=lo&&y<=hi&&natural(w.getBlockAt(x,y,z))&&clean(w.getBlockAt(x,y+1,z)))return y;
        }
        // A wall or overhang can hide the surface. The later edit pass validates every block.
        if(guide>=lo&&guide<=hi&&natural(w.getBlockAt(x,guide,z)))return guide;
        throw bad("No usable natural ground near "+x+", "+guide+", "+z+". Move the route or reduce the width.");
    }
    private Soil adaptiveSoil(World w,Sel s){
        if(s.layout==null)throw bad("Run /terraintrail again to find a route.");
        var live=Relief.live(w,s.width,supports(),s.profile.useStairs(),s.curve).profile(s.profile);
        Map<Long,Cell> floor=new LinkedHashMap<>();
        List<Entry> changes=new ArrayList<>();int cuts=0,fills=0;
        var air=Material.AIR.createBlockData();var support=Material.STONE.createBlockData();
        for(AutoTrail.Tile t:s.layout.deck()){
            var p=t.p();int x=p.x(),z=p.z(),y=p.y();
            loaded(w,x,z);
            AutoTrail.Fit now=live.fit(p);
            if(now==AutoTrail.NO||now.bottom()!=t.bottom()||now.top()!=t.top()||now.paved()!=t.paved())throw bad("The terrain changed near "+x+", "+y+", "+z+". Run /terraintrail again.");
            floor.put(key(x,z),new Cell(new Pos(x,y,z),t.dx(),t.dz(),t.lateral(),t.paved(),t.half()));
            if(t.paved())continue;
            for(int h=t.bottom();h<y;h++){
                Pos at=new Pos(x,h,z);
                changes.add(new Entry(at,at.block(w).getBlockData(),support));fills++;
            }
            if(AutoTrail.fillable(live.read(x,y,z)))fills++;
            for(int h=t.top();h>y;h--){
                Pos at=new Pos(x,h,z);Block block=at.block(w);
                if(block.getType().isAir())continue;
                changes.add(new Entry(at,block.getBlockData(),air));cuts++;
            }
            if(floor.size()+changes.size()>limit)throw bad("Terrain edits exceed "+limit+" blocks. Split the route into sections.");
        }
        for(var a:s.layout.rockAnchors()){
            loaded(w,a.x(),a.z());
            if(live.read(a.x(),a.y(),a.z())!=AutoTrail.ROCK)
                throw bad("A ledge anchor changed. Run /terraintrail again.");
        }
        // Unify fills and ledges: a position may be shared by neighboring buttresses.
        var all=new LinkedHashMap<Pos,Entry>();
        for(Entry e:changes)all.put(e.pos(),e);
        for(var e:s.layout.rock().entrySet()){
            var q=e.getKey();var a=e.getValue();
            loaded(w,q.x(),q.z());
            if(!live.stoneSpace(q.x(),q.y(),q.z()))throw bad("A ledge support is blocked. Run /terraintrail again.");
            Pos at=new Pos(q.x(),q.y(),q.z());
            var rock=w.getBlockAt(a.x(),a.y(),a.z()).getType();
            if(!all.containsKey(at))fills++;
            all.put(at,new Entry(at,at.block(w).getBlockData(),ledgeStone(rock,at).createBlockData()));
        }
        if(all.size()+floor.size()>limit)throw bad("Terrain edits exceed "+limit+" blocks. Split the route into sections.");
        return new Soil(w,s.layout.path(),floor,List.copyOf(all.values()),cuts,fills,s.profile);
    }
    static Material ledgeStone(Material nearby,Pos p){
        double patch=Math.sin(.37*p.x()+.25*p.z()+.60*p.y())+.48*Math.cos(.51*p.z()-.32*p.x());
        return switch(nearby){
            case DEEPSLATE,COBBLED_DEEPSLATE -> patch>.55?Material.COBBLED_DEEPSLATE:Material.DEEPSLATE;
            case RED_SANDSTONE -> patch>.52?Material.CUT_RED_SANDSTONE:Material.RED_SANDSTONE;
            case SANDSTONE -> patch>.52?Material.CUT_SANDSTONE:Material.SANDSTONE;
            case BASALT,SMOOTH_BASALT,BLACKSTONE -> patch>.52?Material.BLACKSTONE:Material.BASALT;
            case TUFF,ANDESITE,GRANITE,DIORITE,CALCITE -> patch>.58?Material.TUFF:nearby;
            default -> patch>.61?Material.COBBLESTONE:patch<-.68?Material.TUFF:Material.ANDESITE;
        };
    }
    private Soil planSoil(World w,Sel s){
        if(s.auto)return adaptiveSoil(w,s);
        int tolerance=s.terraform?terra:1;
        List<Route.P> route=Route.raster(s.points,s.curve);
        int[] land=new int[route.size()];
        Map<Long,Integer> centers=new HashMap<>();
        for(int i=0;i<route.size();i++){
            Route.P p=route.get(i);
            land[i]=ground(w,p.x(),p.y(),p.z(),tolerance+2);
            centers.put(key(p.x(),p.z()),land[i]);
        }
        List<Route.Step> steps=s.profile.shape(Route.grade(route,land,tolerance,s.profile.useStairs()),p->{
            Integer base=centers.get(key(p.x(),p.z()));
            return base!=null&&Math.abs(base-p.y())<=tolerance?6*Math.abs(base-p.y()):-1;
        },p->false);
        LinkedHashMap<Long,Cell> deck=new LinkedHashMap<>();
        Map<Long,Integer> ord=new HashMap<>();
        int radius=s.width/2;
        for(int i=0;i<steps.size();i++){
            Route.P p=steps.get(i).p();
            long k=key(p.x(),p.z());ord.put(k,i);
            deck.put(k,new Cell(new Pos(p.x(),p.y(),p.z()),steps.get(i).dx(),steps.get(i).dz(),0,false,steps.get(i).half()));
        }
        for(int i=0;i<steps.size();i++){
            Route.Step step=steps.get(i);Route.P p=step.p();
            for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++){
                if(!TrailProfile.covers(x,z,radius)||x==0&&z==0)continue;
                int distance=x*x+z*z;long k=key(p.x()+x,p.z()+z);
                Cell old=deck.get(k);
                if(old!=null&&Math.abs(ord.get(k)-i)>radius*2+2 && Math.abs(old.pos().y()-p.y())>1)
                    throw bad("Two heights of the trail overlap. Widen the switchback or use a narrower trail.");
                if(old!=null&&old.lateral()<=distance)continue;
                int dx=step.dx(),dz=step.dz();
                // Only extend a stair sideways. A ledge in front/behind is a flat edge of the path.
                if(dx*x+dz*z!=0){dx=0;dz=0;}
                deck.put(k,new Cell(new Pos(p.x()+x,p.y(),p.z()+z),dx,dz,distance,false,step.half()));
                ord.put(k,i);
            }
        }
        LinkedHashMap<Pos,Entry> changes=new LinkedHashMap<>(); int cuts=0,fills=0;
        BlockData air=Material.AIR.createBlockData(),placeholder=Material.STONE.createBlockData();
        for(Map.Entry<Long,Cell> cc:deck.entrySet()){
            Pos p=cc.getValue().pos();int y=p.y(),x=p.x(),z=p.z();
            loaded(w,x,z);
            if(y-1<w.getMinHeight()||y+3>=w.getMaxHeight())throw bad("Height out of bounds at "+p.fmt()+".");
            Integer center=centers.get(cc.getKey());
            int soil=center==null?ground(w,x,y,z,tolerance):center;
            if(Math.abs(y-soil)>tolerance)throw bad("The edge needs too much excavation at "+p.fmt()+". Reduce the width or move the waypoints.");
            Block floor=p.block(w);
            if(!natural(floor)&&!clean(floor))throw bad("Block must be preserved at "+p.fmt()+" : "+floor.getType()+".");
            Block below=w.getBlockAt(x,y-1,z);
            if(!below.getType().isOccluding()){
                int low=y-1;
                while(low>=Math.max(w.getMinHeight()+1,y-tolerance)&&clean(w.getBlockAt(x,low,z)))low--;
                if(y-low>tolerance+1||!w.getBlockAt(x,low,z).getType().isOccluding())
                    throw bad("No solid support below "+p.fmt()+". Draw closer to the ground or increase the grading limit.");
                for(int yy=low+1;yy<y;yy++){
                    Pos pp=new Pos(x,yy,z); Block ob=pp.block(w); rejectFluid(w,pp);
                    changes.put(pp,new Entry(pp,ob.getBlockData(),placeholder));fills++;
                }
            }
            if(floor.getType().isAir())fills++;
            rejectFluid(w,p);
            for(int yy=Math.max(y+3,soil);yy>y;yy--){
                Pos pp=new Pos(x,yy,z);Block obstacle=pp.block(w);
                if(obstacle.getType().isAir())continue;
                if(!natural(obstacle)&&!clean(obstacle))throw bad("Protected obstacle at "+pp.fmt()+" : "+obstacle.getType()+".");
                if(natural(obstacle)&& yy>Math.max(soil,y+tolerance))
                    throw bad("Rock ceiling is too low at "+pp.fmt()+". Move the route or switch to Grade.");
                if(obstacle.getBlockData() instanceof org.bukkit.block.data.Bisected two){
                    int by=yy+(two.getHalf()==org.bukkit.block.data.Bisected.Half.TOP?-1:1);
                    if(by>y&&by<w.getMaxHeight()){
                        Pos other=new Pos(x,by,z);Block mate=other.block(w);
                        if(mate.getType()==obstacle.getType()){rejectFluid(w,other);changes.put(other,new Entry(other,mate.getBlockData(),air));}
                    }
                }
                rejectFluid(w,pp);
                changes.put(pp,new Entry(pp,obstacle.getBlockData(),air));cuts++;
            }
            // If left hanging after carving, falling terrain would not stay stable on restart.
            int above=Math.max(y+3,soil)+1;
            if(above<w.getMaxHeight() && w.getBlockAt(x,above,z).getType().hasGravity()
                    && changes.containsKey(new Pos(x,above-1,z)))
                throw bad("Unstable sand or gravel above "+p.fmt()+".");
            if(changes.size()+deck.size()>limit)throw bad("Too many block changes. Split the route into smaller sections.");
        }
        return new Soil(w,steps,deck,List.copyOf(changes.values()),cuts,fills,s.profile);
    }
    private void rejectFluid(World w,Pos p){
        if(fluid(p.block(w)))throw bad("Liquid or waterlogged block at "+p.fmt()+".");
        for(int[] d:ADJ){
            int x=p.x()+d[0],y=p.y()+d[1],z=p.z()+d[2];
            if(y<w.getMinHeight()||y>=w.getMaxHeight())continue;
            if(!w.isChunkLoaded(x>>4,z>>4))throw bad("Load the nearby chunk at "+p.fmt()+" to check the liquids.");
            if(fluid(w.getBlockAt(x,y,z)))throw bad("Water or lava immediately next to "+p.fmt()+". Shift the trail.");
        }
    }
    static final class Heat {
        final World world;
        final int min,max;
        final Map<Long,byte[]> columns=new HashMap<>();
        Heat(World world){this.world=world;min=world.getMinHeight();max=world.getMaxHeight();}
        boolean near(Pos p){
            // Check above the lava as well as beside it: lava can ignite
            // nearby wooden blocks via air even without occupying the deck.
            for(int x=p.x()-3;x<=p.x()+3;x++)for(int z=p.z()-3;z<=p.z()+3;z++){
                if(!world.isChunkLoaded(x>>4,z>>4))return true;
                var column=columns.computeIfAbsent(key(x,z),k->new byte[max-min]);
                for(int y=Math.max(min,p.y()-4);y<=Math.min(max-1,p.y()+2);y++){
                    int i=y-min;
                    if(column[i]==0)column[i]=(byte)(world.getBlockAt(x,y,z).getType()==Material.LAVA?2:1);
                    if(column[i]==2)return true;
                }
            }
            return false;
        }
    }
    private Plan materialize(Soil s,Theme t,int width){
        ArrayList<Entry> entries=new ArrayList<>();
        BlockData fill=t.fill.createBlockData();
        Heat heatMap=new Heat(s.w());
        for(Entry e:s.terrain()){
            Material old=e.old().getMaterial();
            if(e.next().getMaterial()==Material.STONE){
                BlockData support=old==Material.LAVA||fill.getMaterial().isBurnable()&&heatMap.near(e.pos())?
                    Material.BASALT.createBlockData():fill;
                entries.add(new Entry(e.pos(),e.old(),support));
            }else entries.add(e);
        }
        ArrayList<Pos> trace=new ArrayList<>();
        int stairs=0,slabs=0;
        for(Cell cell:s.floor().values()){
            Pos p=cell.pos();
            trace.add(p);
            if(cell.paved())continue;
            BlockData before=p.block(s.w()).getBlockData(),after=t.tread(cell,width,s.profile(),before);
            boolean heat=before.getMaterial()==Material.LAVA||after.getMaterial().isBurnable()&&heatMap.near(p);
            if(heat&&(before.getMaterial()==Material.LAVA||after.getMaterial().isBurnable())){
                if(before.getMaterial()==Material.LAVA&&!cell.half()&&s.profile()!=TrailProfile.SLABS)
                    after=Theme.BASALTWALL.surface(cell,width,s.profile().useStairs(),before);
                else {
                    after=Theme.BASALTWALL.tread(cell,width,s.profile(),before);
                    if(before.getMaterial()==Material.LAVA&&after instanceof Slab slab&&slab.getType()==Slab.Type.TOP)
                        slab.setType(Slab.Type.DOUBLE);
                }
            }
            if(!before.equals(after))entries.add(new Entry(p,before,after));
            if(after instanceof Stairs)stairs++;
            if(after instanceof Slab)slabs++;
        }
        if(entries.size()<limit)entries.addAll(PathDetails.borders(s,t,width,limit-entries.size(),heatMap));
        var unique=new LinkedHashMap<Pos,Entry>();
        for(Entry edit:entries)unique.merge(edit.pos(),edit,(first,last)->new Entry(first.pos(),first.old(),last.next()));
        unique.values().removeIf(edit->edit.old().equals(edit.next()));
        if(unique.size()>limit)throw bad("Too many block changes.");
        return new Plan(s.w(),List.copyOf(unique.values()),List.copyOf(trace),s.cuts(),s.fills(),stairs,slabs,t.title);
    }
    void build(Player p,Sel s,Theme t){
        if(job!=null||pendingUndo!=null)throw bad("A trail job is already running. Try again in a few seconds.");
        if(!p.getWorld().getUID().equals(s.world))throw bad("Return to the world where you marked the waypoints.");
        // Recompute: terrain, chunks and other edits may have changed since preview.
        Soil soil;
        try{
            soil=planSoil(p.getWorld(),s);
            if(s.auto&&(s.prepared==null||!s.prepared.terrain().equals(soil.terrain())||s.prepared.fills()!=soil.fills()))
                throw bad("The terrain changed. Run /terraintrail for an updated preview.");
        }catch(IllegalArgumentException ex){
            if(s.auto){s.changed();clearSurvey(p.getUniqueId());p.closeInventory();}
            throw ex;
        }
        Plan plan=materialize(soil,t,s.width);
        if(plan.changes().isEmpty())throw bad("No blocks need to change.");
        start(p,plan,false);
        p.closeInventory();s.changed();clearSurvey(p.getUniqueId());
        msg(p,"Building: "+t.title+" • "+plan.changes().size()+" block changes.");
    }
    private TrailHistory.Stack stack(TrailHistory.Key key, World w) {
        TrailHistory.Stack cached=history.get(key);if(cached!=null)return cached;
        try{
            var loaded=historyStore.load(key,w);
            if(history.size()>=24)history.remove(history.keySet().iterator().next());
            history.put(key,loaded);return loaded;
        }catch(Exception ex){
            getLogger().warning("Could not read the trail history: "+ex.getMessage());
            throw bad("Trail history could not be read. The saved file was left intact.");
        }
    }
    void undo(Player p,boolean cautious){replay(p,true,cautious);}
    void replay(Player p,boolean backwards,boolean cautious){
        if(job!=null||pendingUndo!=null)throw bad("A trail job is running. Wait for it to finish.");
        var h=stack(new TrailHistory.Key(p.getUniqueId(),p.getWorld().getUID()),p.getWorld());
        Plan orig=(backwards?h.undo():h.redo()).peekFirst();
        if(orig==null)throw bad(backwards?"Nothing to undo in this world. Only jobs made with this version are kept through restarts.":"Nothing to redo in this world.");
        var edits=new ArrayList<Entry>(orig.changes().size());
        for(Entry e:orig.changes())edits.add(backwards?new Entry(e.pos(),e.next(),e.old()):e);
        // Restore supports before their dependents and fluids after the bed.
        edits.sort(Comparator.comparingInt((Entry e)->replayOrder(e.next()))
            .thenComparingInt(e->e.next().getMaterial().isAir()?-e.pos().y():e.pos().y()));
        Plan plan=new Plan(orig.w(),List.copyOf(edits),List.of(),0,0,0,0,orig.title());
        Job work=new Job(p.getUniqueId(),plan,backwards?Run.UNDO:Run.REDO);
        work.overwrite=backwards&&!cautious;
        LinkedHashSet<Long> chunks=new LinkedHashSet<>();
        for(Entry e:edits)chunks.add(key(e.pos().x()>>4,e.pos().z()>>4));
        pendingUndo=work;
        msg(p,(backwards?"Restoring: ":"Rebuilding: ")+orig.title()+". Checking the affected chunks first.");
        loadUndoNext(p,work,chunks.iterator());
    }
    private static int replayOrder(BlockData data){
        Material m=data.getMaterial();
        if(m.isAir())return 0;
        if(m==Material.WATER||m==Material.LAVA||data instanceof org.bukkit.block.data.Waterlogged w&&w.isWaterlogged())return 3;
        if(clearable(m)||m==Material.FARMLAND)return 2;
        return 1;
    }
    enum Run { BUILD, UNDO, REDO }
    static final class Job {
        final UUID owner; Plan plan; final Run mode; boolean overwrite; final Set<Long> tickets=new HashSet<>();
        final Map<Pos,BlockData> fringe=new LinkedHashMap<>();
        int i;long verifyAt;TrailHistory.Stack history;
        Job(UUID owner,Plan plan,Run mode){this.owner=owner;this.plan=plan;this.mode=mode;}
    }
    private void loadUndoNext(Player p,Job work,Iterator<Long> chunks){
        if(pendingUndo!=work||!isEnabled())return;
        while(chunks.hasNext()){
            long k=chunks.next();int x=(int)(k>>32),z=(int)k;World w=work.plan.w();
            if(w.isChunkLoaded(x,z)){if(work.tickets.add(k))hold(w,k);continue;}
            w.getChunkAtAsync(x,z,false).whenComplete((chunk,error)->{
                if(!isEnabled())return;
                getServer().getScheduler().runTask(this,()->{
                    if(pendingUndo!=work)return;
                    if(error!=null||chunk==null||!w.isChunkLoaded(x,z)){
                        release(work);pendingUndo=null;err(p,"Could not reload a chunk needed for this job.");return;
                    }
                    if(work.tickets.add(k))hold(w,k);
                    loadUndoNext(p,work,chunks);
                });
            });
            return;
        }
        pendingUndo=null;
        if(!p.isOnline()||!p.hasPermission(PERM)||!work.plan.w().equals(p.getWorld())){release(work);return;}
        try{
            if(work.overwrite){
                int conflicts=prepareOverwrite(work);
                if(conflicts>0)msg(p,"Undoing the last job: "+conflicts+" block(s) edited since the job will also be restored.");
            }
        }catch(RuntimeException ex){release(work);err(p,ex.getMessage());return;}
        try{begin(work);}catch(IllegalArgumentException ex){err(p,ex.getMessage());}
    }
    private int prepareOverwrite(Job work){
        Plan plan=work.plan;
        List<Entry> refreshed=new ArrayList<>(plan.changes().size());
        int conflicts=0;
        for(Entry edit:plan.changes()){
            Pos pos=edit.pos();
            loaded(plan.w(),pos.x(),pos.z());
            Block block=edit.pos().block(plan.w());
            BlockData current=block.getBlockData();
            if(!current.equals(edit.old())){
                if(block.getState() instanceof org.bukkit.block.TileState)
                    throw bad("A chest or other block with stored data was added at "+pos.fmt()+". Move it before undoing.");
                conflicts++;
            }
            // Keep the new live state for rolling back our own undo if anything
            // changes during execution. Never enlarge the original set of positions.
            refreshed.add(new Entry(pos,current,edit.next()));
        }
        work.plan=new Plan(plan.w(),List.copyOf(refreshed),plan.trace(),plan.cuts(),plan.fills(),plan.steps(),plan.slabs(),plan.title());
        return conflicts;
    }
    private void start(Player p,Plan plan,boolean undo){begin(new Job(p.getUniqueId(),plan,undo?Run.UNDO:Run.BUILD));}
    private void begin(Job work){
        Plan plan=work.plan;
        try {
            work.history=stack(new TrailHistory.Key(work.owner,plan.w().getUID()),plan.w());
            for(Entry e:plan.changes()){
                Pos pos=e.pos();loaded(plan.w(),pos.x(),pos.z());
                if(!e.old().equals(pos.block(plan.w()).getBlockData()))
                    throw bad((work.mode==Run.UNDO?"A block changed after the job; safe undo stopped at ":
                            work.mode==Run.REDO?"A block has changed since undo; redo stopped at ":"The terrain changed at ")+pos.fmt()+".");
                if(pos.block(plan.w()).getState() instanceof org.bukkit.block.TileState)
                    throw bad("A block with stored data must be preserved at "+pos.fmt()+".");
            }
            for(Entry e:plan.changes())holdJob(work,e.pos());
            if(work.mode==Run.BUILD) captureFringe(work);
            job=work;
        }catch(RuntimeException ex){release(work);throw ex;}
    }
    private void holdJob(Job job,Pos pos){
        int x=pos.x()>>4,z=pos.z()>>4;
        if(job.tickets.add(key(x,z)))hold(job.plan.w(),key(x,z));
    }
    private static boolean fragile(Material m){
        return clearable(m)||m.hasGravity()||m==Material.FARMLAND||m==Material.WATER||m==Material.LAVA||
            m==Material.DIRT_PATH||m==Material.GRASS_BLOCK||m==Material.MYCELIUM||m==Material.PODZOL;
    }
    private void captureFringe(Job work){
        World w=work.plan.w();var footprint=new HashSet<Pos>();var checked=new HashSet<Pos>();var wetChecked=new HashSet<Pos>();
        for(Entry e:work.plan.changes())footprint.add(e.pos());
        for(Entry e:work.plan.changes()){
            Pos p=e.pos();boolean wet=e.old().getMaterial()==Material.WATER||e.old().getMaterial()==Material.LAVA;
            // Sample the stepped shoulder too: a grass or snow block
            // beside a stair is often one full block below the edit.
            for(int dx=-1;dx<=1;dx++)for(int dy=-2;dy<=2;dy++)for(int dz=-1;dz<=1;dz++){
                if(Math.abs(dx)+Math.abs(dy)+Math.abs(dz)>3)continue;
                Pos near=new Pos(p.x()+dx,p.y()+dy,p.z()+dz);
                if(near.y()<w.getMinHeight()||near.y()>=w.getMaxHeight()||footprint.contains(near)||
                        !w.isChunkLoaded(near.x()>>4,near.z()>>4))continue;
                // Air only matters next to a possible fluid change; otherwise
                // record blocks that can react when their support changes.
                boolean first=checked.add(near);
                if(!first&&(!wet||work.fringe.containsKey(near)||!wetChecked.add(near)))continue;
                if(wet)wetChecked.add(near);
                Block b=near.block(w);Material t=b.getType();
                if((fragile(t)||wet&&t.isAir())&&!(b.getState() instanceof org.bukkit.block.TileState)){
                    if(work.fringe.size()>=36000)return;
                    work.fringe.put(near,b.getBlockData());holdJob(work,near);
                }
            }
        }
    }
    private Plan recordActual(Job work){
        Plan p=work.plan;var actual=new ArrayList<Entry>();
        for(Entry e:p.changes()){
            BlockData landed=e.pos().block(p.w()).getBlockData();
            if(!landed.equals(e.old()))actual.add(new Entry(e.pos(),e.old(),landed));
        }
        for(var e:work.fringe.entrySet()){
            Block b=e.getKey().block(p.w());BlockData before=e.getValue(),now=b.getBlockData();
            if(!before.equals(now)&&!(b.getState() instanceof org.bukkit.block.TileState)
                    &&(before.getMaterial()!=now.getMaterial()||!clearable(before.getMaterial())))
                actual.add(new Entry(e.getKey(),before,now));
            if(actual.size()==50000)break;
        }
        return new Plan(p.w(),List.copyOf(actual),p.trace(),p.cuts(),p.fills(),p.steps(),p.slabs(),p.title());
    }
    private void finishJob(Job work,Player player){
        Plan plan=work.plan;
        if(work.mode==Run.BUILD){
            Plan recorded=recordActual(work);
            if(!recorded.changes().isEmpty())work.history.built(recorded);
        }else{
            // Confirm the written result before moving the history cursor.
            for(Entry e:plan.changes()){
                Block b=e.pos().block(plan.w());
                if(!b.getBlockData().equals(e.next()))
                    throw bad("Terrain did not stay restored at "+e.pos().fmt()+". The history entry was retained.");
            }
            work.history.moved(work.mode==Run.UNDO);
        }
        try{historyStore.save(new TrailHistory.Key(work.owner,plan.w().getUID()),work.history);}
        catch(Exception ex){
            getLogger().warning("Could not save trail history: "+ex.getMessage());
            if(player!=null)msg(player,"Trail history is available in memory only for this job.");
        }
        release(work);job=null;
        if(player!=null)msg(player,switch(work.mode){
            case UNDO -> "Trail and terrain restored. Run /terraintrail redo to rebuild it.";
            case REDO -> "Trail rebuilt. Run /terraintrail undo to revert it.";
            case BUILD -> "Trail complete: "+plan.steps()+" stair blocks, "+plan.slabs()+" slabs. Run /terraintrail undo to revert it.";
        });
    }
    private void release(Job j){
        for(long k:j.tickets)drop(j.plan.w(),k);
        j.tickets.clear();
    }
    private void rollback(Job j){
        World w=j.plan.w();
        for(int i=j.i-1;i>=0;i--){
            Entry e=j.plan.changes().get(i);Block b=e.pos().block(w);
            if(b.getBlockData().equals(e.next())) b.setBlockData(e.old(),false);
        }
        release(j);job=null;
    }
    @EventHandler(priority=EventPriority.HIGH)
    public void busyBreak(BlockBreakEvent e){if(isJobChunk(e.getBlock()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGH)
    public void busyPlace(BlockPlaceEvent e){if(isJobChunk(e.getBlock()))e.setCancelled(true);}
    private boolean isJobChunk(Block b){
        return job!=null && b.getWorld().equals(job.plan.w()) && job.tickets.contains(key(b.getX()>>4,b.getZ()>>4));
    }
    private void tick(){
        clock++;
        if(clock%20==0)surveys.entrySet().removeIf(entry->{
            Survey g=entry.getValue();
            if(g.rev==g.sel.revision&&clock<=g.expires)return false;
            if(g.rev==g.sel.revision){
                g.sel.computing=false;g.sel.prepared=null;g.sel.layout=null;g.sel.until=0;
                var player=getServer().getPlayer(entry.getKey());
                if(player!=null&&player.getOpenInventory().getTopInventory().getHolder(false) instanceof Menu)
                    player.closeInventory();
            }
            releaseSurvey(g);return true;
        });
        if(job!=null){
            Job j=job;World w=j.plan.w();Player player=getServer().getPlayer(j.owner);
            try {
                for(int n=0;n<batch&&j.i<j.plan.changes().size();n++){
                    Entry e=j.plan.changes().get(j.i); Block b=e.pos().block(w);
                    if(!b.getBlockData().equals(e.old()))throw bad("Another change occurred at "+e.pos().fmt()+".");
                    b.setBlockData(e.next(),false);j.i++;
                }
                if(j.i==j.plan.changes().size()){
                    if(j.verifyAt==0)j.verifyAt=clock+3;
                    if(clock>=j.verifyAt)finishJob(j,player);
                }
            }catch(RuntimeException ex){
                getLogger().warning("Trail job interrupted: "+ex.getMessage());rollback(j);
                if(player!=null)err(player,"Trail job interrupted; its edits were rolled back: "+ex.getMessage());
            }
        }
        if(clock%12==0)for(Player p:getServer().getOnlinePlayers()){
            Sel s=players.get(p.getUniqueId());
            if(s==null||!p.hasPermission(PERM))continue;
            markers(p,s);
            if(s.prepared==null||s.until<clock||!s.prepared.w().equals(p.getWorld()))continue;
            Location here=p.getLocation();
            List<Route.Step> path=s.prepared.steps();
            int every=Math.max(1,path.size()/160);
            for(int i=0;i<path.size();i+=every){
                Route.Step t=path.get(i); Route.P a=t.p();
                double x=a.x()+.5,y=a.y()+(t.half()?.68:1.18),z=a.z()+.5;
                if(here.distanceSquared(new Location(p.getWorld(),x,y,z))>75*75)continue;
                Particle.DustOptions dust=new Particle.DustOptions(t.dx()!=0||t.dz()!=0?Color.fromRGB(255,172,54):t.half()?Color.fromRGB(120,242,207):Color.fromRGB(86,224,132),.9f);
                p.spawnParticle(Particle.DUST,x,y,z,1,0,0,0,0,dust);
            }
            if(s.width>1){
                int i=0,stride=Math.max(1,(s.prepared.floor().size()-path.size()+179)/180);
                var blue=new Particle.DustOptions(Color.fromRGB(124,182,235),.7f);
                for(Cell cell:s.prepared.floor().values()){
                    if(cell.lateral()==0||i++%stride!=0)continue;
                    Pos b=cell.pos();
                    double x=b.x()+.5,y=b.y()+(cell.half()?.63:1.13),z=b.z()+.5;
                    if(here.distanceSquared(new Location(p.getWorld(),x,y,z))<=75*75)
                        p.spawnParticle(Particle.DUST,x,y,z,1,0,0,0,0,blue);
                }
            }
        }
    }
}
