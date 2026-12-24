package dev.fieldlab.bdstudio;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import java.nio.file.*;
import java.util.*;

public final class BDStudioPlugin extends JavaPlugin implements CommandExecutor, TabCompleter {
    private BDStudioSpawner spawner;
    @Override public void onEnable(){ spawner=new BDStudioSpawner(this); getCommand("bdstudio").setExecutor(this);getCommand("bdstudio").setTabCompleter(this); getServer().getScheduler().runTask(this,()->getLogger().info("Recovered "+spawner.recoverLoadedEntities()+" tagged displays.")); }
    @Override public void onDisable(){ if(spawner!=null) spawner.removeAll(); }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] a){
        if(a.length==0){sender.sendMessage("/bdstudio load <file> [id] | remove <id> | list");return true;}
        try {switch(a[0].toLowerCase(Locale.ROOT)){
            case "load" -> {if(!(sender instanceof Player p))throw new IllegalArgumentException("Run load in game as a player.");if(a.length<2||a.length>3)throw new IllegalArgumentException("Usage: /bdstudio load <file> [id]");String file=a[1];if(file.contains("..")||file.contains("/")||file.contains("\\"))throw new IllegalArgumentException("Use a file name inside plugins/BDStudioPaper/models");Path dir=getDataFolder().toPath().resolve("models");Files.createDirectories(dir);Path sample=getDataFolder().toPath().resolve("models/sample.bdstudio");if(!Files.exists(sample)){try(var in=getResource("models/sample.bdstudio")){if(in!=null)Files.copy(in,sample);}}BDStudioDocument doc=new BDStudioReader().read(dir.resolve(file));String id=a.length==3?a[2]:file.replaceAll("\\.[^.]+$","");spawner.spawn(id,p.getWorld(),p.getLocation(),doc,BDStudioSpawner.SpawnOptions.defaults()).whenComplete((pair,error)->getServer().getScheduler().runTask(this,()->{if(error!=null)sender.sendMessage(ChatColor.RED+"Spawn failed and rolled back: "+error.getMessage());else sender.sendMessage(ChatColor.GREEN+"Loaded "+pair.entityIds().size()+" displays as "+id);}));sender.sendMessage("Loading "+doc.roots().size()+" root nodes in batches...");}
            case "remove" -> {if(a.length!=2)throw new IllegalArgumentException("Usage: /bdstudio remove <id>");sender.sendMessage(spawner.remove(a[1])?ChatColor.GREEN+"Removed "+a[1]:ChatColor.YELLOW+"No loaded pair named "+a[1]);}
            case "list" -> {spawner.pairs().forEach(p->sender.sendMessage(p.id()+": "+p.entityIds().size()+" displays in "+p.world().getName()));}
            default -> sender.sendMessage("/bdstudio load <file> [id] | remove <id> | list");
        }} catch(Exception e){sender.sendMessage(ChatColor.RED+e.getMessage());} return true;
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){if(args.length==1)return List.of("load","remove","list");if(args.length==2&&args[0].equalsIgnoreCase("remove"))return spawner.pairs().stream().map(BDStudioSpawner.Pair::id).toList();return List.of();}
}
