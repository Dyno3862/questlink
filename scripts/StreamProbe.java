import dev.questlink.core.*;
import java.io.*;
import java.net.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;

/** Developer-only network probe. Reads the ephemeral pairing key from stdin, never logs it. */
public final class StreamProbe {
    public static void main(String[] args) throws Exception {
        String code=new BufferedReader(new InputStreamReader(System.in)).readLine();
        try(Socket socket=new Socket("127.0.0.1",Integer.parseInt(args[0]))) {
            socket.setSoTimeout(12000);
            SecureChannel channel=SecureChannel.connect(socket.getInputStream(),socket.getOutputStream(),"",SecureChannel.normalizeCode(code));
            channel.send(SecureChannel.HELLO,"{\"remember\":false}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if(channel.receive().type!=SecureChannel.WELCOME)throw new IOException("Missing welcome");
            channel.send(SecureChannel.PING,new byte[0]);
            boolean portrait=false,landscape=false;
            BufferedImage lastPortrait=null,lastLandscape=null;
            long start=System.currentTimeMillis(),lastPing=0; int frames=0;
            while(System.currentTimeMillis()-start<25000) {
                if(System.currentTimeMillis()-lastPing>1500){channel.send(SecureChannel.PING,new byte[0]);lastPing=System.currentTimeMillis();}
                SecureChannel.Packet p=channel.receive();
                if(p.type!=SecureChannel.FRAME) continue;
                DataInputStream input=new DataInputStream(new ByteArrayInputStream(p.data));int w=input.readInt(),h=input.readInt();input.readLong();
                BufferedImage image=ImageIO.read(new ByteArrayInputStream(p.data,16,p.data.length-16));
                if(image==null)throw new IOException("JPEG decode failed");
                frames++;
                if(w<h) lastPortrait=image; else lastLandscape=image;
                if(w<h && !portrait){portrait=true;System.out.println("PORTRAIT "+w+"x"+h+" JPEG "+image.getWidth()+"x"+image.getHeight());System.out.flush();}
                if(w>h && !landscape){landscape=true;System.out.println("LANDSCAPE "+w+"x"+h+" JPEG "+image.getWidth()+"x"+image.getHeight());System.out.flush();}
            }
            if(!portrait || !landscape) throw new IOException("Missing orientation: portrait="+portrait+" landscape="+landscape);
            ImageIO.write(lastPortrait,"png",new File("artifacts/probe-portrait.png"));
            ImageIO.write(lastLandscape,"png",new File("artifacts/probe-landscape.png"));
            if((lastLandscape.getRGB(lastLandscape.getWidth()*3/4,lastLandscape.getHeight()/2)&0xffffff)==0) throw new IOException("Landscape fixture did not fill rotated capture");
            System.out.println("PASS: authenticated stream, JPEG decode, portrait and landscape; frames="+frames);
        }
    }
}
