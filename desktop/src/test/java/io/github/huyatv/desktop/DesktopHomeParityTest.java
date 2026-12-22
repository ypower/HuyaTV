package io.github.huyatv.desktop;

import java.awt.*;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class DesktopHomeParityTest {
    @Test public void paidBookmarkShowsPaidBadgeRatherThanOffline() throws Exception {
        Path state=Files.createTempDirectory("huya-paid-parity");System.setProperty("huyatv.stateDir",state.toString());
        SwingUtilities.invokeAndWait(()->{
            FavoritesStore store=new FavoritesStore(state.resolve("rooms.json"),false);
            store.upsert(new RoomBookmark("154825","主播昵称","赛事","","PAID"));
            DesktopApp app=new DesktopApp(store,true);
            try {app.home();assertEquals("付费直播",card(app.getRoot()).getBadge());assertEquals("主播昵称",card(app.getRoot()).getHeading());}
            finally {app.close();}
        });
    }
    @Test public void aFavoritesStatusUpdateDoesNotCancelAnOpeningRoom() throws Exception {
        Path state=Files.createTempDirectory("huya-navigation-parity");System.setProperty("huyatv.stateDir",state.toString());
        var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);DesktopApp[] app=new DesktopApp[1];
        try {
            SwingUtilities.invokeAndWait(()->{try {
                app[0]=new DesktopApp(new FavoritesStore(state.resolve("rooms.json"),false),true);app[0].home();
                var repository=DesktopApp.class.getDeclaredField("repository");repository.setAccessible(true);
                repository.set(app[0],new io.github.huyatv.firetv.data.HuyaRepository(url->{entered.countDown();try {release.await();}catch(InterruptedException error){throw new RuntimeException(error);}return "";}));
                app[0].openRoom("13579");
            }catch(Exception e){throw new RuntimeException(e);}});
            assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(()->{try {
                var generation=DesktopApp.class.getDeclaredField("generation");generation.setAccessible(true);int before=generation.getInt(app[0]);
                var getter=DesktopApp.class.getDeclaredMethod("getAccount");getter.setAccessible(true);
                ((DesktopAccountController)getter.invoke(app[0])).add(new RoomBookmark("24680","本机收藏","","",""),true);
                assertEquals("Account status must not invalidate media navigation",before,generation.getInt(app[0]));
            }catch(Exception e){throw new RuntimeException(e);}});
        } finally {SwingUtilities.invokeAndWait(()->{if(app[0]!=null)app[0].close();});release.countDown();}
    }
    @Test public void anOfflineRoomKeepsItsNameAndShowsAnOfflineBadge() throws Exception {
        Path state=Files.createTempDirectory("huya-offline-parity");System.setProperty("huyatv.stateDir",state.toString());
        SwingUtilities.invokeAndWait(()->{
            FavoritesStore store=new FavoritesStore(state.resolve("rooms.json"),false);
            store.upsert(new RoomBookmark("13579","主播昵称","等待开播","","OFF"));
            DesktopApp app=new DesktopApp(store,true);
            try {app.home();assertEquals("未开播",card(app.getRoot()).getBadge());assertEquals("主播昵称",card(app.getRoot()).getHeading());}
            finally {app.close();}
        });
    }
    @Test public void homeShowsAccountSyncAndCollapsedRoomEntry() throws Exception {
        Path state=Files.createTempDirectory("huya-home-parity");
        System.setProperty("huyatv.stateDir",state.toString());
        SwingUtilities.invokeAndWait(()->{
            Theme.INSTANCE.install();
            DesktopApp app=new DesktopApp(new FavoritesStore(state.resolve("rooms.json"),false),true);
            try {
                app.home();
                assertNotNull("Windows needs the same account entry as APK",button(app.getRoot(),"扫码登录"));
                assertNotNull("Manual favorites synchronization must stay visible",button(app.getRoot(),"同步收藏"));
                AbstractButton add=button(app.getRoot(),"添加房间");assertNotNull(add);
                Component entry=find(app.getRoot(),"roomEntry");assertNotNull(entry);assertFalse(entry.isVisible());
                add.doClick();assertTrue(entry.isVisible());
            } finally {app.close();}
        });
    }
    @Test public void aLocalBookmarkCanBeRemovedFromItsCardMenu() throws Exception {
        Path state=Files.createTempDirectory("huya-delete-parity");System.setProperty("huyatv.stateDir",state.toString());
        SwingUtilities.invokeAndWait(()->{
            FavoritesStore store=new FavoritesStore(state.resolve("rooms.json"),false);
            store.upsert(new RoomBookmark("13579","主播","标题","",""));
            DesktopApp app=new DesktopApp(store,true);
            try {
                app.home();MediaCard card=card(app.getRoot());assertNotNull(card);
                AbstractButton remove=button(card.getComponentPopupMenu(),"从本机删除");assertNotNull(remove);remove.doClick();
                assertTrue(store.rooms().isEmpty());assertNull(card(app.getRoot()));
            } finally {app.close();}
        });
    }
    private static AbstractButton button(Container root,String text){
        for(Component c:root.getComponents()){
            if(c instanceof AbstractButton b && b.getText().equals(text))return b;
            if(c instanceof Container nested){AbstractButton b=button(nested,text);if(b!=null)return b;}
        }return null;
    }
    private static Component find(Container root,String name){
        for(Component c:root.getComponents()){
            if(name.equals(c.getName()))return c;
            if(c instanceof Container nested){Component found=find(nested,name);if(found!=null)return found;}
        }return null;
    }
    private static MediaCard card(Container root){
        for(Component c:root.getComponents()){
            if(c instanceof MediaCard m)return m;
            if(c instanceof Container nested){MediaCard found=card(nested);if(found!=null)return found;}
        }return null;
    }
}
