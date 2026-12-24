package dev.fieldlab.bdstudio;

import org.bukkit.*;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Main-thread, batched spawn lifecycle and pairing registry. */
public final class BDStudioSpawner {
    public record SpawnOptions(int entitiesPerTick, boolean loadChunks, boolean persistent) {
        public SpawnOptions { if (entitiesPerTick < 1) throw new IllegalArgumentException("entitiesPerTick must be positive"); }
        public static SpawnOptions defaults(){ return new SpawnOptions(24, true, true); }
    }
    public record Pair(String id, World world, List<UUID> entityIds) { public Pair { entityIds=List.copyOf(entityIds); } }
    private final Plugin plugin; private final NamespacedKey ownerKey, pairKey; private final Map<String, Pair> pairs=new HashMap<>(); private final Map<UUID,ChunkPos> entityChunks=new HashMap<>();
    public BDStudioSpawner(Plugin plugin){this.plugin=Objects.requireNonNull(plugin); ownerKey=new NamespacedKey(plugin,"bdstudio_owner"); pairKey=new NamespacedKey(plugin,"bdstudio_pair");}

    /** Must be called on the server thread. On any failure, already-created entities are removed. */
    public CompletableFuture<Pair> spawn(String id, World world, Location origin, BDStudioDocument document, SpawnOptions options) {
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("spawn must be called on the server thread");
        if (id==null || !id.matches("[A-Za-z0-9_.-]{1,64}")) throw new IllegalArgumentException("invalid pair id");
        if (pairs.containsKey(id)) throw new IllegalArgumentException("pair already exists: "+id);
        List<Placed> placements=new ArrayList<>(); Matrix4f identity=new Matrix4f();
        for (BDStudioDocument.Node n:document.roots()) flatten(n,identity,placements);
        CompletableFuture<Pair> result=new CompletableFuture<>(); List<Entity> spawned=new ArrayList<>(); int[] cursor={0}; final int[] taskId={-1};
        BukkitTask task=Bukkit.getScheduler().runTaskTimer(plugin,()->{
            try {
                int end=Math.min(cursor[0]+options.entitiesPerTick(),placements.size());
                while(cursor[0]<end){ Placed p=placements.get(cursor[0]++); Location at=origin;
                    int cx=at.getBlockX()>>4, cz=at.getBlockZ()>>4;
                    if(!world.isChunkLoaded(cx,cz) && (!options.loadChunks() || !world.loadChunk(cx,cz,true))) throw new IllegalStateException("chunk unavailable at "+cx+","+cz);
                    Display display=world.spawn(origin,p.node.block()?BlockDisplay.class:TextDisplay.class);
                    display.getPersistentDataContainer().set(ownerKey,PersistentDataType.STRING,plugin.getName()); display.getPersistentDataContainer().set(pairKey,PersistentDataType.STRING,id);
                    display.setPersistent(options.persistent()); setTransform(display,p.matrix);
                    if(p.node.block()) ((BlockDisplay)display).setBlock(Bukkit.createBlockData("minecraft:"+p.node.name()));
                    else { TextDisplay text=(TextDisplay)display; net.kyori.adventure.text.format.TextColor tc=net.kyori.adventure.text.format.TextColor.fromHexString(p.node().color()); text.text(tc==null?net.kyori.adventure.text.Component.text(p.node().text()):net.kyori.adventure.text.Component.text(p.node().text(),tc)); text.setAlignment(TextDisplay.TextAlignment.CENTER); text.setDefaultBackground(false); text.setTextOpacity((byte)Math.max(0,Math.min(255,Math.round(p.node().alpha()*255)))); }
                    spawned.add(display);
                }
                if(cursor[0]>=placements.size()){ Pair pair=new Pair(id,world,spawned.stream().map(Entity::getUniqueId).toList()); pairs.put(id,pair); for(Entity entity:spawned) entityChunks.put(entity.getUniqueId(),new ChunkPos(entity.getLocation().getBlockX()>>4,entity.getLocation().getBlockZ()>>4)); result.complete(pair); Bukkit.getScheduler().cancelTask(taskId[0]); }
            } catch(Throwable failure){ spawned.forEach(Entity::remove); result.completeExceptionally(failure); Bukkit.getScheduler().cancelTask(taskId[0]); }
        },0L,1L);
        taskId[0]=task.getTaskId();
        return result;
    }
    private static void flatten(BDStudioDocument.Node n, Matrix4f parent,List<Placed> out){ float[] a=n.matrix(); Matrix4f local=new Matrix4f(a[0],a[4],a[8],a[12],a[1],a[5],a[9],a[13],a[2],a[6],a[10],a[14],a[3],a[7],a[11],a[15]); Matrix4f combined=new Matrix4f(parent).mul(local); if(n.collection()) n.children().forEach(c->flatten(c,combined,out)); else out.add(new Placed(n,combined)); }
    private static void setTransform(Display d, Matrix4f matrix){
        Vector3f t=matrix.getTranslation(new Vector3f()), scale=matrix.getScale(new Vector3f()); Quaternionf q=matrix.getUnnormalizedRotation(new Quaternionf());
        d.setTransformation(new Transformation(t,q,scale,new Quaternionf()));
    }

    private record Placed(BDStudioDocument.Node node,Matrix4f matrix){}
    private record ChunkPos(int x,int z){}
    public Optional<Pair> find(String id){return Optional.ofNullable(pairs.get(id));}
    public boolean remove(String id){ Pair pair=pairs.remove(id); if(pair==null)return false; for(UUID uuid:pair.entityIds()){Entity e=pair.world().getEntity(uuid); if(e==null){ChunkPos cp=entityChunks.get(uuid);if(cp!=null){pair.world().loadChunk(cp.x,cp.z,true);e=pair.world().getEntity(uuid);}} if(e!=null && id.equals(e.getPersistentDataContainer().get(pairKey,PersistentDataType.STRING)))e.remove();entityChunks.remove(uuid);} return true; }
    public int removeAll(){int n=pairs.size();new ArrayList<>(pairs.keySet()).forEach(this::remove); return n;}
    /** Rebuild in-memory pair index after restart; only entities tagged by this plugin are included. */
    public int recoverLoadedEntities(){int n=0; for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities()){String owner=e.getPersistentDataContainer().get(ownerKey,PersistentDataType.STRING), id=e.getPersistentDataContainer().get(pairKey,PersistentDataType.STRING); if(plugin.getName().equals(owner)&&id!=null){Pair p=pairs.get(id);List<UUID> ids=new ArrayList<>(p==null?List.of():p.entityIds());ids.add(e.getUniqueId());pairs.put(id,new Pair(id,w,ids));entityChunks.put(e.getUniqueId(),new ChunkPos(e.getLocation().getBlockX()>>4,e.getLocation().getBlockZ()>>4));n++;}} return n;}
    public Collection<Pair> pairs(){return List.copyOf(pairs.values());}
}
