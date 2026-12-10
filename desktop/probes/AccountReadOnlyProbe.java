import io.github.huyatv.desktop.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.swing.*;
import javax.imageio.ImageIO;

/** Explicit own-account QR acceptance; creates no local bookmarks or pending writes. */
public class AccountReadOnlyProbe {
    static Image find(Component c){
        if(c instanceof JLabel l && l.getIcon() instanceof ImageIcon icon)return icon.getImage();
        if(c instanceof Container box)for(Component child:box.getComponents()){Image image=find(child);if(image!=null)return image;}return null;
    }
    public static void main(String[] args) throws Exception {
        Path parent=Path.of(args[0]).toAbsolutePath();Files.createDirectories(parent);Path state=Files.createTempDirectory(parent,"readonly-account-");
        Path qr=Path.of(args[1]),report=Path.of(args[2]);Files.deleteIfExists(qr);
        JFrame[] frame=new JFrame[1];DesktopAccountController[] panel=new DesktopAccountController[1];
        try {
            SwingUtilities.invokeAndWait(()->{Theme.INSTANCE.install();frame[0]=new JFrame("虎牙 TV · Windows扫码验证");frame[0].add(new JLabel("扫码后只读取昵称与关注，不修改收藏",SwingConstants.CENTER));frame[0].setSize(500,180);frame[0].setLocationRelativeTo(null);frame[0].setVisible(true);panel[0]=new DesktopAccountController(state,new FavoritesStore(state.resolve("rooms.json"),false),()->kotlin.Unit.INSTANCE);panel[0].showAccount(frame[0]);});
            long end=System.nanoTime()+180_000_000_000L;boolean imageSaved=false,verified=false;
            while(System.nanoTime()<end){
                if(!imageSaved){Image[] image=new Image[1];SwingUtilities.invokeAndWait(()->{for(Window w:frame[0].getOwnedWindows()){Image found=find(w);if(found!=null){image[0]=found;break;}}});if(image[0]!=null){var bitmap=new BufferedImage(300,300,BufferedImage.TYPE_INT_RGB);var graphics=bitmap.createGraphics();graphics.setColor(Color.WHITE);graphics.fillRect(0,0,300,300);graphics.drawImage(image[0],20,20,260,260,null);graphics.dispose();ImageIO.write(bitmap,"png",qr.toFile());imageSaved=true;System.out.println("QR_READY");}}
                if(panel[0].getSignedIn()&&!panel[0].getBusy()&&panel[0].getStatus().contains("已双向同步")){verified=true;break;}Thread.sleep(400);
            }
            boolean result=verified;SwingUtilities.invokeAndWait(()->{try {Files.writeString(report,"qr_displayed="+Files.exists(qr)+" login_verified="+result+" following_count="+(result?panel[0].visibleRooms().size():0)+" nickname_received="+(result&&!panel[0].getNickname().isBlank())+" account_modified=false");}catch(Exception e){throw new RuntimeException(e);}});
        } finally {SwingUtilities.invokeAndWait(()->{if(panel[0]!=null)panel[0].close();if(frame[0]!=null){for(Window w:frame[0].getOwnedWindows())w.dispose();frame[0].dispose();}});new DesktopAccountVault(state.resolve("session.dpapi")).clear();}
        System.exit(0);
    }
}
