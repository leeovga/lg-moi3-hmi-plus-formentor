package moi3.performance;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class CarplayMenuSettingsTest {
    private static int passed;
    private static void check(boolean value,String name){
        if(!value)throw new AssertionError(name);
        passed++;
    }
    private static byte[] bytes(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    private static void reject(Runnable test,String label){
        try{test.run();}catch(IllegalArgumentException|IllegalStateException expected){passed++;return;}
        throw new AssertionError(label);
    }
    public static void main(String[] args)throws Exception{
        Path root=Paths.get(args[0]);
        Path sourceFile=root.resolve("map-sources.ini"),clusterFile=root.resolve("cluster.ini");
        byte[] source=bytes("cluster=android_auto\nnavigation_tile=native_navigation\n");
        Files.write(sourceFile,source);
        Files.write(clusterFile,bytes("[image]\noffset_x=10\n"));
        byte[] cluster=Files.readAllBytes(clusterFile);
        System.setProperty("moi3.map.sources.file",sourceFile.toString());
        System.setProperty("moi3.cluster.settings.file",clusterFile.toString());
        check(!CarplayMenuSettings.checked(121),"default off");
        check(CarplayMenuSettings.revision()==0,"initial revision");
        check(CarplayMenuSettings.eventCount()==1,"initial event");
        check(!CarplayMenuSettings.enabled(128),"start blocked");
        check(!CarplayMenuSettings.enabled(129),"reset initially disabled");
        check(CarplayMenuSettings.information(128),"start read-only");
        check(CarplayMenuSettings.navigation(120)&&CarplayMenuSettings.navigation(130),"navigation rows");
        check(CarplayMenuSettings.config(121)&&!CarplayMenuSettings.config(120),"settings page only");
        check(CarplayMenuSettings.diagnostic(140)&&!CarplayMenuSettings.diagnostic(130),"diagnostics page only");
        check(CarplayMenuSettings.diagnostic(141)&&!CarplayMenuSettings.diagnostic(142),"only available events");
        Set<Integer> ids=new HashSet<Integer>();
        for(int kind:CarplayMenuSettings.subpageKinds()){
            check(ids.add(kind)&&CarplayMenuSettings.owns(kind)&&kind!=120,"unique subpage row "+kind);
            check(CarplayMenuSettings.config(kind)!=(kind>=131&&kind<=145),"disjoint page "+kind);
        }
        check(ids.size()==26,"complete row list");
        check(!CarplayMenuSettings.owns(119)&&!CarplayMenuSettings.owns(147),"ID bounds");
        CarplayMenuSettings.assertDisjoint(ClusterMapSettings.kinds());
        CarplayMenuSettings.assertDisjoint(new int[]{117,118});
        reject(()->CarplayMenuSettings.assertDisjoint(new int[]{117,120}),"collision rejection");
        reject(()->CarplayMenuSettings.assertDisjoint(new int[]{146}),"last ID collision");
        int[] expected={117,119,115,100,101,102,103,104,105,106,107,109,110,111,112,113,114,116};
        check(Arrays.equals(expected,ClusterMapSettings.kinds()),"AA rows/order preserved without old trial");
        check(ClusterMapSettings.owns(117)&&ClusterMapSettings.owns(118),"existing map sources");
        check(ClusterMapSettings.enabled(117)&&ClusterMapSettings.enabled(119),"AA enabled");
        for(int kind=120;kind<=146;kind++)check(!ClusterMapSettings.owns(kind),"no old routing "+kind);
        check(Arrays.equals(MapSourceSettings.parse(source),new int[]{1,0}),"AA/native parse");
        check(Arrays.equals(MapSourceSettings.parse(bytes("cluster=native_navigation\nnavigation_tile=android_auto\n")),new int[]{0,1}),"native/AA parse");
        reject(()->MapSourceSettings.parse(bytes("cluster=carplay\nnavigation_tile=native_navigation\n")),"CarPlay is not an AA source value");
        check(ClusterMapSettings.selected(117)==1&&ClusterMapSettings.selected(118)==0,"read existing preferences");
        CarplayMenuSettings.action(128);
        check(CarplayMenuSettings.revision()==0,"blocked start cannot change model");
        CarplayMenuSettings.action(121);
        check(CarplayMenuSettings.checked(121)&&CarplayMenuSettings.enabled(129),"local preference armed");
        check(!CarplayMenuSettings.enabled(128),"armed does not unlock start");
        check(CarplayMenuSettings.revision()==1&&CarplayMenuSettings.eventCount()==2,"preference audit");
        for(int kind=-1;kind<=148;kind++)if(kind!=121&&kind!=129)CarplayMenuSettings.action(kind);
        check(CarplayMenuSettings.revision()==1&&CarplayMenuSettings.checked(121),"all other actions inert");
        CarplayMenuSettings.action(129);
        check(!CarplayMenuSettings.checked(121)&&!CarplayMenuSettings.enabled(129),"local preference reset");
        check(CarplayMenuSettings.revision()==2,"reset increments revision");
        CarplayMenuSettings.action(129);
        check(CarplayMenuSettings.revision()==2,"disabled reset no-op");
        for(int i=0;i<80;i++) {
            CarplayMenuSettings.action(121);
            if(CarplayMenuSettings.enabled(128))throw new AssertionError("start became enabled");
        }
        check(CarplayMenuSettings.eventCount()==30,"bounded event list");
        check(CarplayMenuSettings.revision()==82,"monotonic revision");
        for(int kind=141;kind<=145;kind++)check(CarplayMenuSettings.diagnostic(kind),"five latest visible");
        check(!CarplayMenuSettings.diagnostic(146),"apps pending is not event");
        for(String locale:new String[]{"en","es"}){
            TileText.setLocale(locale);
            check(CarplayMenuSettings.title(false).equals(CarplayMenuSettings.label(120)),"localized title "+locale);
            check(CarplayMenuSettings.title(true).equals(CarplayMenuSettings.label(130)),"localized diagnostics "+locale);
            for(int kind=120;kind<=146;kind++)check(!CarplayMenuSettings.label(kind).isEmpty(),"localized row "+kind+" "+locale);
            check(CarplayMenuSettings.label(141).equals(TileText.text("maps.carplay.menu.event.PREF_OFF")),"latest event "+locale);
            CarplayMenuSettings.action(121);
            check(CarplayMenuSettings.label(141).equals(TileText.text("maps.carplay.menu.event.PREF_ON")),"on event "+locale);
            CarplayMenuSettings.action(129);
            check(CarplayMenuSettings.label(141).equals(TileText.text("maps.carplay.menu.event.PREF_RESET")),"reset event "+locale);
            CarplayMenuSettings.action(121);CarplayMenuSettings.action(121);
        }
        check(Arrays.equals(source,Files.readAllBytes(sourceFile)),"source file unchanged");
        check(Arrays.equals(cluster,Files.readAllBytes(clusterFile)),"cluster file unchanged");
        try(java.util.stream.Stream<Path> files=Files.list(root)){
            check(files.count()==2,"no request files written");
        }
        System.out.println("Java checks passed: "+passed);
    }
}
