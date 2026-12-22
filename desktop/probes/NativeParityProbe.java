import io.github.huyatv.desktop.*;
import io.github.huyatv.firetv.core.*;
import io.github.huyatv.firetv.data.*;
import uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent;
import kotlin.Unit;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;
import javax.imageio.ImageIO;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef.HWND;

/** Opt-in Windows native integration probe. Uses isolated state, anonymous public media and no account changes. */
public class NativeParityProbe {
    static <T> T edt(Callable<T> action) throws Exception {var task=new FutureTask<T>(action);SwingUtilities.invokeAndWait(task);return task.get();}
    static Object field(Object object,String name) throws Exception {var f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);}
    static void check(boolean value,String error){if(!value)throw new IllegalStateException(error);}
    static void waitFor(Callable<Boolean> condition,int seconds,String error) throws Exception {
        long end=System.nanoTime()+seconds*1_000_000_000L;
        while(System.nanoTime()<end){if(condition.call())return;Thread.sleep(200);}throw new IllegalStateException(error);
    }
    static void capture(JFrame frame,Path path) throws Exception {
        var bounds=edt(()->frame.getBounds());ImageIO.write(new Robot(frame.getGraphicsConfiguration().getDevice()).createScreenCapture(bounds),"png",path.toFile());
    }
    static boolean captionless(JFrame frame){return (User32.INSTANCE.GetWindowLong(new HWND(Native.getWindowPointer(frame)),-16)&0x00c00000)==0;}
    static void controlledIdle(WindowPlayer test) throws Exception {
        // Physical mouse movement from a person must not invalidate the integration observation.
        // ControlVisibility's unit tests cover the exact five-second boundary.
        edt(()->{
            var last=NativePlayer.class.getDeclaredField("lastInteraction");last.setAccessible(true);
            last.setLong(test.player,System.nanoTime()/1_000_000-5500);
            var tick=NativePlayer.class.getDeclaredMethod("tick");tick.setAccessible(true);tick.invoke(test.player);
            check(!((JPanel)field(test.player,"controls")).isVisible(),"Chrome did not clear after controlled 5500ms idle");
            return null;
        });
    }
    static long seekAcknowledged(WindowPlayer test,long requested,boolean paused,String label) throws Exception {
        long started=System.nanoTime(),nearSince=0,last=0;
        while((System.nanoTime()-started)/1_000_000<18_000) {
            var nativeStatus=test.component.mediaPlayer().status();long elapsed=(System.nanoTime()-started)/1_000_000;
            last=nativeStatus.time();long pending=edt(()->(Long)field(test.player,"pendingPosition"));
            boolean ready=paused?nativeStatus.state().toString().equals("PAUSED"):nativeStatus.isPlaying();
            boolean close=last>=requested-2000 && last<=requested+(paused?2000:elapsed+4000);
            if(ready && nativeStatus.isSeekable() && pending==0 && close) {
                if(nearSince==0)nearSince=System.nanoTime();
                if((System.nanoTime()-nearSince)/1_000_000>=1500) {
                    System.out.println(label+" requested_ms="+requested+" acknowledged_ms="+last+" wait_ms="+elapsed+" seekable=true state="+nativeStatus.state());
                    return last;
                }
            } else nearSince=0;
            Thread.sleep(200);
        }
        throw new IllegalStateException(label+" did not settle: requested_ms="+requested+" actual_ms="+last+" state="+test.component.mediaPlayer().status().state());
    }
    static final class WindowPlayer implements AutoCloseable {
        final JFrame frame;final NativePlayer player;final EmbeddedMediaPlayerComponent component;final Path output;
        WindowPlayer(RoomInfo room,HuyaRepository repo,ExecutorService executor,Path state) throws Exception {
            output=state.getParent();
            frame=edt(()->{Theme.INSTANCE.install();var f=new JFrame("HuyaTV native parity verification");f.setSize(1180,760);f.setLocationRelativeTo(null);f.setAlwaysOnTop(true);return f;});
            player=edt(()->{var p=new NativePlayer(frame,room,repo,executor,()->Unit.INSTANCE,()->Unit.INSTANCE,()->Unit.INSTANCE,state);frame.setContentPane(p);frame.setVisible(true);p.start();return p;});
            component=(EmbeddedMediaPlayerComponent)field(player,"component");
            component.mediaPlayer().audio().setMute(true);
        }
        void decoded() throws Exception {waitFor(()->{var stats=component.mediaPlayer().media().info().statistics();return stats!=null && stats.decodedVideo()>=20 && component.mediaPlayer().status().time()>1000;},35,"Native video did not decode and advance");}
        @Override public void close() throws Exception {
            String snapshot=edt(player::diagnosticsSnapshot)+"\nraw_time_ms="+component.mediaPlayer().status().time()+" length_ms="+component.mediaPlayer().status().length()+" state="+component.mediaPlayer().status().state()+" seekable="+component.mediaPlayer().status().isSeekable()+"\n"+edt(()->((DesktopMessage)field(player,"message")).getText())+"\n"+((DesktopPlaybackDiagnostics)field(player,"diagnostics")).recent()+"\n\n";
            Files.writeString(output.resolve("closing-diagnostics.txt"),snapshot,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
            edt(()->{player.close();frame.dispose();return null;});
        }
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("java.net.useSystemProxies","true");
        String mode=args[0],id=args[1];Path dir=Path.of(args[2]).toAbsolutePath();Files.createDirectories(dir);
        var evidence=new ArrayList<String>();var executor=Executors.newFixedThreadPool(3);
        try(var session=new HuyaSession()) {
            var repo=new HuyaRepository(url->session.get(url));var room=mode.equals("vod")?repo.loadVideo(id):repo.loadPlaybackRoom(id);
            try(var test=new WindowPlayer(room,repo,executor,dir.resolve("state"))) {
                var player=test.player;test.decoded();
                evidence.add("kind="+room.getKind()+" decoded_video="+test.component.mediaPlayer().media().info().statistics().decodedVideo());
                check(!player.getDanmaku().getEnabled(),"Danmaku must start off");
                controlledIdle(test);
                evidence.add("windowed_idle_hide=true default_danmaku_off=true idle_observation=controlled_5500ms");
                edt(()->{player.toggleFullscreen();return null;});controlledIdle(test);
                check(captionless(test.frame),"Fullscreen kept the Windows title bar");
                evidence.add("fullscreen_idle_hide=true");
                if(room.getKind()!=ContentKind.VOD) {
                    edt(()->{player.getDanmaku().setEnabled(true);player.getDanmaku().configure(DanmakuDensity.RICH,DanmakuArea.BOTTOM);return null;});
                    waitFor(()->edt(()->player.getBullets().getWindow().isVisible()),15,"Danmaku native overlay not visible");
                    Thread.sleep(3000);
                    check(captionless(test.frame),"Opening danmaku left borderless fullscreen");
                    evidence.add("danmaku_overlay="+edt(player.getBullets()::snapshot));
                    edt(()->{player.getBullets().offer(new DanmakuMessage("布局验证 · 底部弹幕","layout-sample"));return null;});Thread.sleep(1700);
                    capture(test.frame,dir.resolve("fullscreen-overlay.png"));
                    evidence.add("injected_layout_sample=true native_overlay_captured=true");
                } else {
                    edt(()->{player.getDanmaku().setEnabled(true);return null;});check(!player.getDanmaku().getEnabled(),"VOD must not use present live chat");
                }
                edt(()->{player.key(KeyEvent.VK_SPACE);return null;});
                waitFor(()->test.component.mediaPlayer().status().state().toString().equals("PAUSED"),10,"Pause did not settle");
                check(!test.component.mediaPlayer().status().isPlaying(),"Pause failed");
                if(room.getKind()!=ContentKind.LIVE) {
                    long before=test.component.mediaPlayer().status().time();edt(()->{player.key(KeyEvent.VK_RIGHT);return null;});
                    seekAcknowledged(test,before+5_000,true,"PAUSED_SEEK");
                    check(!test.component.mediaPlayer().status().isPlaying(),"Seeking unexpectedly resumed playback");
                    evidence.add("paused_seek_preserves_intent=true");
                }
                long beforeQuality=test.component.mediaPlayer().status().time();
                edt(()->{((JButton)field(player,"quality")).doClick();return null;});
                var popup=edt(()->Arrays.stream(MenuSelectionManager.defaultManager().getSelectedPath()).filter(x->x instanceof JPopupMenu).map(x->(JPopupMenu)x).findFirst().orElseThrow());
                var expected=QualityOptions.INSTANCE.choices(room.getStreams()).stream().map(QualityOptions.INSTANCE::display).toList();
                var actual=edt(()->Arrays.stream(popup.getComponents()).filter(x->x instanceof JMenuItem).map(x->((JMenuItem)x).getText()).skip(1).toList());
                check(expected.equals(actual),"Quality menu differs from backend order/names");
                edt(()->{((JMenuItem)popup.getComponent(popup.getComponentCount()-1)).doClick();popup.setVisible(false);MenuSelectionManager.defaultManager().clearSelectedPath();return null;});
                if(room.getKind()!=ContentKind.LIVE)seekAcknowledged(test,beforeQuality,true,"PAUSED_QUALITY");
                else waitFor(()->test.component.mediaPlayer().status().state().toString().equals("PAUSED"),15,"Paused quality did not settle");
                check(!test.component.mediaPlayer().status().isPlaying(),"Quality change unexpectedly resumed paused playback");
                evidence.add("backend_quality_menu=true paused_quality_change=true");
                edt(()->{player.toggleFullscreen();return null;});Thread.sleep(500);capture(test.frame,dir.resolve("windowed-controls.png"));
                Files.writeString(dir.resolve("diagnostics.txt"),edt(player::diagnosticsSnapshot));
            }
            if(room.getKind()==ContentKind.VOD) {
                var history=new DesktopPlaybackHistory(dir.resolve("state/history.json"));long saved=history.position(room.getVideoId());check(saved>0,"Resume position was not persisted");
                try(var resumed=new WindowPlayer(room,repo,executor,dir.resolve("state"))) {
                    resumed.decoded();long actual=seekAcknowledged(resumed,saved,false,"VOD_RESUME");
                    System.out.println("VOD_RESUME requested_ms="+saved+" acknowledged_ms="+actual);
                    check(actual>=saved-2000,"VOD did not restore saved position");evidence.add("vod_resume_verified_ms="+saved);
                }
            }
        } finally {executor.shutdownNow();}
        check(Arrays.stream(Window.getWindows()).noneMatch(Window::isVisible),"Probe left a visible window");
        evidence.add("all_windows_closed=true real_account_modified=false");Files.writeString(dir.resolve("report.txt"),String.join("\n",evidence));evidence.forEach(System.out::println);
        System.exit(0); // OkHttp's shared dispatcher may otherwise keep this standalone test JVM alive for its idle timeout.
    }
}
