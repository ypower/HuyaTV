import io.github.huyatv.desktop.*;
import io.github.huyatv.firetv.core.*;
import io.github.huyatv.firetv.data.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import javax.swing.*;

/** Deterministic actual VLC VOD seek and message layout regression. */
public class SeekGestureProbe {
    public static void main(String[] args)throws Exception {
        var output=Path.of(args[0]).toAbsolutePath();Files.createDirectories(output);
        var wav=output.resolve("fixture.wav");int samples=8000*120;
        var data=java.nio.ByteBuffer.allocate(44+samples*2).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        data.put("RIFF".getBytes()).putInt(36+samples*2).put("WAVEfmt ".getBytes()).putInt(16).putShort((short)1).putShort((short)1).putInt(8000).putInt(16000).putShort((short)2).putShort((short)16).put("data".getBytes()).putInt(samples*2);
        for(int i=0;i<samples;i++)data.putShort((short)(1000*Math.sin(i*2*Math.PI*440/8000)));Files.write(wav,data.array());
        var stream=new StreamVariant("fixture",wav.toUri().toString(),"fixture",128000,"local","wav",0,true,"fixture");
        var room=new RoomInfo("fixture","Local seek fixture","fixture","fixture",ContentKind.VOD,0,List.of(stream),"fixture",128);
        var executor=Executors.newSingleThreadExecutor();
        try(var test=new NativeParityProbe.WindowPlayer(room,new HuyaRepository(url->{throw new AssertionError("No network expected");}),executor,output.resolve("state-"+System.nanoTime()))) {
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().isPlaying(),10,"Fixture did not play");
            // WindowPlayer mutes its generic probe. Establish the audible baseline explicitly before testing user mute/restore.
            test.component.mediaPlayer().audio().setMute(false);
            NativeParityProbe.waitFor(()->!test.component.mediaPlayer().audio().isMute(),5,"Could not establish audible fixture baseline");
            Thread.sleep(500);
            NativeParityProbe.check(!test.component.mediaPlayer().audio().isMute(),"Audible baseline did not settle");
            NativeParityProbe.waitFor(()->NativeParityProbe.edt(()->test.component.videoSurfaceComponent().hasFocus()),5,"Video surface did not receive initial keyboard focus");
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().state().toString().equals("PAUSED"),10,"Fixture did not pause");
            long before=test.component.mediaPlayer().status().time();
            NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_RIGHT,true);test.player.seekKey(KeyEvent.VK_RIGHT,true);test.player.seekKey(KeyEvent.VK_RIGHT,false);return null;});
            NativeParityProbe.seekAcknowledged(test,before+5000,true,"TAP5S_DUPLICATE_SUPPRESSED");
            NativeParityProbe.waitFor(()->!NativeParityProbe.edt(()->(Boolean)NativeParityProbe.field(NativeParityProbe.field(test.player,"seekMute"),"active")) && !test.component.mediaPlayer().audio().isMute(),6,"Seek mute did not restore after release");
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().isPlaying(),5,"Could not resume to test audible mute");
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_M);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().audio().isMute(),3,"Could not establish user mute");
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().state().toString().equals("PAUSED"),5,"Could not pause muted player");
            NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_LEFT,true);test.player.seekKey(KeyEvent.VK_LEFT,false);return null;});
            NativeParityProbe.waitFor(()->!NativeParityProbe.edt(()->(Boolean)NativeParityProbe.field(NativeParityProbe.field(test.player,"seekMute"),"active")),6,"Premuted seek did not settle");
            NativeParityProbe.check(NativeParityProbe.edt(()->Boolean.TRUE.equals(NativeParityProbe.field(NativeParityProbe.field(test.player,"seekMute"),"desired"))),"Seek lost stored user mute intent");
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().isPlaying() && test.component.mediaPlayer().audio().isMute(),5,"Seek did not preserve audible mute on resume");
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_M);return null;});
            NativeParityProbe.waitFor(()->!test.component.mediaPlayer().audio().isMute(),3,"Could not clear user mute");
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().state().toString().equals("PAUSED"),5,"Could not pause for hold test");
            NativeParityProbe.check(!NativeParityProbe.edt(()->((DesktopSeekFeedback)NativeParityProbe.field(test.player,"seekFeedback")).isVisible()),"Feedback did not hide after release grace");
            long start=test.component.mediaPlayer().status().time();
            NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_RIGHT,true);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().audio().isMute(),2,"Held seek was audible");
            long lastTarget=NativeParityProbe.edt(()->((DesktopSeekFeedback)NativeParityProbe.field(test.player,"seekFeedback")).getTarget());
            long holdDeadline=System.currentTimeMillis()+3500;boolean accelerated=false;
            while(System.currentTimeMillis()<holdDeadline) {
                Thread.sleep(40);
                long next=NativeParityProbe.edt(()->((DesktopSeekFeedback)NativeParityProbe.field(test.player,"seekFeedback")).getTarget());
                if(next-lastTarget>=10000) {accelerated=true;break;}
                lastTarget=next;
            }
            NativeParityProbe.check(accelerated,"Actual held seek never accelerated to 10 seconds");
            NativeParityProbe.waitFor(()->NativeParityProbe.edt(()->((DesktopSeekFeedback)NativeParityProbe.field(test.player,"seekFeedback")).getTarget())>=start+15000,3,"Hold did not produce continuous steps");
            NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_RIGHT,false);return null;});
            String feedback=NativeParityProbe.edt(()->((DesktopSeekFeedback)NativeParityProbe.field(test.player,"seekFeedback")).getText());
            NativeParityProbe.check(feedback.contains("/ 02:00") && feedback.contains("+"+((NativeParityProbe.edt(()->((DesktopSeekFeedback)NativeParityProbe.field(test.player,"seekFeedback")).getTarget())-start)/1000)+"秒"),"Feedback missing total/cumulative offset: "+feedback);
            long target=NativeParityProbe.edt(()->((DesktopSeekFeedback)NativeParityProbe.field(test.player,"seekFeedback")).getTarget());
            NativeParityProbe.check(target>=start+10000,"Hold did not repeat");
            NativeParityProbe.seekAcknowledged(test,target,true,"HELD_PAUSED");Thread.sleep(500);
            NativeParityProbe.check(Math.abs(test.component.mediaPlayer().status().time()-target)<1000,"Release continued seek");
            for(String action:List.of("focus","dialog","pause")) {
                NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_RIGHT,true);if(action.equals("focus"))test.frame.dispatchEvent(new WindowEvent(test.frame,WindowEvent.WINDOW_DEACTIVATED));else if(action.equals("dialog")){((JButton)NativeParityProbe.field(test.player,"quality")).doClick();MenuSelectionManager.defaultManager().clearSelectedPath();}else test.player.key(KeyEvent.VK_SPACE);return null;});
                Thread.sleep(600);NativeParityProbe.check(NativeParityProbe.edt(()->((SeekGesture)NativeParityProbe.field(test.player,"gesture")).getActiveDirection())==0,"Cancel failed: "+action);
                if(action.equals("pause"))NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
            }
            String prompt="付费内容需使用官方客户端确认权限。<html> & 长错误信息 ".repeat(80);
            int volume=test.component.mediaPlayer().audio().volume();
            NativeParityProbe.edt(()->{test.player.key(KeyEvent.VK_SPACE);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().isPlaying(),5,"Could not resume fixture");
            NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_RIGHT,true);return null;});
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().audio().isMute(),2,"Playing seek was audible");
            Thread.sleep(500);NativeParityProbe.edt(()->{test.player.seekKey(KeyEvent.VK_RIGHT,false);return null;});
            NativeParityProbe.waitFor(()->!NativeParityProbe.edt(()->(Boolean)NativeParityProbe.field(NativeParityProbe.field(test.player,"seekMute"),"active")) && !test.component.mediaPlayer().audio().isMute() && test.component.mediaPlayer().status().isPlaying(),7,"Playing seek did not restore audio/playback");
            long resumedAt=test.component.mediaPlayer().status().time();
            NativeParityProbe.waitFor(()->test.component.mediaPlayer().status().time()>resumedAt+300,3,"Playback did not advance after release");
            NativeParityProbe.check(volume==test.component.mediaPlayer().audio().volume(),"Seek changed volume");
            for(int width:new int[]{640,1180}) {
                NativeParityProbe.edt(()->{test.player.message("正在缓冲… ".repeat(100));test.frame.setSize(width,width==640?560:760);return null;});
                Thread.sleep(300);
                NativeParityProbe.check(NativeParityProbe.edt(()->((DesktopMessage)NativeParityProbe.field(test.player,"message")).getHeight())<=48,"Routine buffer status grew");
                NativeParityProbe.capture(test.frame,output.resolve("buffer-"+width+".png"));
            }
            NativeParityProbe.edt(()->{test.player.message(prompt);test.frame.setSize(640,560);return null;});Thread.sleep(400);NativeParityProbe.capture(test.frame,output.resolve("message-small.png"));
            NativeParityProbe.edt(()->{var method=NativePlayer.class.getDeclaredMethod("showError",String.class);method.setAccessible(true);method.invoke(test.player,prompt);return null;});
            Thread.sleep(300);NativeParityProbe.capture(test.frame,output.resolve("fatal-640.png"));
            NativeParityProbe.edt(()->{test.player.message("正在缓冲…");return null;});
            NativeParityProbe.edt(()->{test.frame.setSize(1180,760);return null;});Thread.sleep(400);NativeParityProbe.capture(test.frame,output.resolve("message-wide.png"));
            NativeParityProbe.capture(test.frame,output.resolve("fatal-1180.png"));
            NativeParityProbe.check(NativeParityProbe.edt(()->((DesktopMessage)NativeParityProbe.field(test.player,"message")).getText()).equals(prompt),"Prompt overwritten");
            Files.writeString(output.resolve("report.txt"),"actual_vlc=true tap5s=true duplicate_suppressed=true held_repeat=true accelerated_10s=true seek_muted=true seek_mute_restored=true premuted_preserved=true release_stops=true cancellation=true paused_intent=true playing_seek_muted=true playing_audio_restored=true volume_preserved=true compact_buffer=true fatal_retained=true long_plaintext_prompt=true\n");
        } finally {executor.shutdownNow();}System.exit(0);
    }
}
