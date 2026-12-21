package app.voxaegis;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.io.*;
import java.util.*;
import java.util.prefs.Preferences;
import javax.sound.sampled.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import org.vosk.Model;

public final class Studio extends JFrame {
    static final Color INK=new Color(23,24,32),SUB=new Color(88,90,110),VIOLET=new Color(98,60,202);
    static final String[] names={"Live","Voice","Screen"};
    final Preferences prefs=Preferences.userNodeForPackage(Studio.class);
    final File folder=new File(System.getProperty("user.home"),"VoxAegis");
    final AudioFormat format=new AudioFormat(16000,16,1,true,false);
    final JComboBox<Device> input=new JComboBox<>(),output=new JComboBox<>();
    final JComboBox<String> delay=new JComboBox<>(new String[]{"1.2 s","2.4 s","3.6 s"});
    final Pill[] tabs=new Pill[3];
    final Pill action=new Pill("Start live output"),panic=new Pill("Mute now"),words=new Pill("Word list"),open=new Pill("Recordings");
    final JLabel title=label("Live studio",34,true),tip=label("",14,false),status=label("Ready",17,true),detail=label("",14,false);
    final JPanel controls=glass();
    int mode;
    volatile int level;
    volatile boolean running,stop,muted;
    volatile Filter filter;
    int cuts,missed;
    File latest;
    static final class Device{
        Mixer.Info info;Device(Mixer.Info i){info=i;}
        public String toString(){return info==null?"System default":info.getName();}
        Line line(DataLine.Info spec)throws Exception{return info==null?AudioSystem.getLine(spec):AudioSystem.getMixer(info).getLine(spec);}
    }
    static JLabel label(String text,int size,boolean bold){
        JLabel l=new JLabel(text,SwingConstants.CENTER);
        l.setFont(new Font("Segoe UI",bold?Font.BOLD:Font.PLAIN,size));l.setForeground(bold?INK:SUB);return l;
    }
    static final class Pill extends JButton{
        boolean selected;
        Pill(String text){
            super(text);setFont(new Font("Segoe UI",Font.BOLD,14));setForeground(INK);
            setOpaque(false);setBorderPainted(false);setContentAreaFilled(false);setFocusPainted(false);
            setPreferredSize(new Dimension(130,48));setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
        @Override protected void paintComponent(Graphics g){
            Graphics2D p=(Graphics2D)g.create();int w=getWidth(),h=getHeight();
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            p.setColor(new Color(0,0,40,15));p.fillRoundRect(2,5,w-4,h-5,h,h);
            p.setPaint(new GradientPaint(0,0,selected?new Color(209,225,255):Color.WHITE,w,h,
                    selected?new Color(255,218,243):new Color(235,236,243)));
            p.fillRoundRect(2,1,w-5,h-6,h,h);
            p.setColor(hasFocus()?VIOLET:Color.WHITE);p.setStroke(new BasicStroke(2));
            p.drawRoundRect(2,1,w-5,h-6,h,h);
            if(getModel().isPressed()){p.setColor(new Color(90,36,170,30));p.fillRoundRect(2,1,w-5,h-6,h,h);}
            p.dispose();super.paintComponent(g);
        }
    }
    final class Ribbon extends JComponent {
        protected void paintComponent(Graphics g){
            Graphics2D p=(Graphics2D)g.create();int w=getWidth(),h=getHeight();
            if(w<2||h<2){p.dispose();return;}
            p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            p.setPaint(new LinearGradientPaint(0,0,w,0,new float[]{0,.2f,.45f,.72f,1},new Color[]{
                new Color(0x2021c5ff,true),new Color(0x701a89ff,true),new Color(0x88542eff,true),
                new Color(0x8cff1873,true),new Color(0x35ffad20,true)}));
            double t=System.nanoTime()/1e9;
            for(int s=0;s<2;s++)for(int k=0;k<35;k++){
                Path2D line=new Path2D.Double();double f=k/34.0;
                for(int x=0;x<=w;x+=3){
                    double u=x/(double)w;
                    double y=h*(.5+(.216+.00145*level)*Math.sin(Math.PI*u)*
                        (Math.sin(13*u+.91*t+1.7*f+s*3)+.47*Math.cos(21*u-.88*t+3*f)));
                    if(x==0)line.moveTo(x,y);else line.lineTo(x,y);
                }
                p.draw(line);
            }
            p.dispose();
        }
    }
    static JPanel glass(){
        JPanel p=new JPanel(new GridLayout(1,3,15,0)){
            @Override protected void paintComponent(Graphics g){
                Graphics2D t=(Graphics2D)g.create();int w=getWidth(),h=getHeight();
                t.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                t.setPaint(new GradientPaint(0,0,new Color(249,250,255),w,h,new Color(235,236,242)));
                t.fillRoundRect(1,1,w-3,h-3,40,40);t.setColor(Color.WHITE);t.setStroke(new BasicStroke(2));t.drawRoundRect(1,1,w-3,h-3,40,40);t.dispose();
            }
        };
        p.setOpaque(false);p.setBorder(new EmptyBorder(12,20,16,20));return p;
    }
    static JPanel transparent(LayoutManager layout){JPanel panel=new JPanel(layout);panel.setOpaque(false);return panel;}
    static void field(JPanel row,String name,JComponent value){
        JPanel box=transparent(new BorderLayout(0,6));box.add(label(name,13,false),BorderLayout.NORTH);box.add(value);row.add(box);
    }
    Studio(){
        super("VoxAegis");
        setMinimumSize(new Dimension(820,620));setSize(960,700);setLocationRelativeTo(null);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter(){public void windowClosing(WindowEvent e){
            if(running){stopNow();return;}dispose();System.exit(0);
        }});
        JPanel root=new JPanel(new BorderLayout(0,13));setContentPane(root);root.setBackground(new Color(242,243,248));
        root.setBorder(new EmptyBorder(18,30,22,30));
        JPanel top=transparent(new BorderLayout());root.add(top,BorderLayout.NORTH);
        top.add(label("VoxAegis",23,true),BorderLayout.WEST);
        JPanel strip=transparent(new FlowLayout(FlowLayout.CENTER,3,0));
        for(int i=0;i<3;i++){
            final int ix=i;
            tabs[i]=new Pill(names[i]);tabs[i].setPreferredSize(new Dimension(108,47));
            tabs[i].addActionListener(e->{mode=ix;refresh();});strip.add(tabs[i]);
        }
        top.add(strip);top.add(words,BorderLayout.EAST);
        JPanel main=transparent(new BorderLayout(0,5));root.add(main);
        JPanel headings=transparent(new GridLayout(2,1));headings.add(title);headings.add(tip);main.add(headings,BorderLayout.NORTH);
        Ribbon ribbon=new Ribbon();main.add(ribbon);new javax.swing.Timer(54,e->ribbon.repaint()).start();
        JPanel bottom=transparent(new BorderLayout(0,12));main.add(bottom,BorderLayout.SOUTH);
        JPanel buttons=transparent(new FlowLayout(FlowLayout.CENTER,10,0));
        action.setPreferredSize(new Dimension(225,56));action.selected=true;buttons.add(action);buttons.add(panic);bottom.add(buttons,BorderLayout.NORTH);
        input.addItem(new Device(null));output.addItem(new Device(null));
        for(Mixer.Info info:AudioSystem.getMixerInfo()){
            if(AudioSystem.getMixer(info).isLineSupported(new DataLine.Info(TargetDataLine.class,format)))input.addItem(new Device(info));
            if(AudioSystem.getMixer(info).isLineSupported(new DataLine.Info(SourceDataLine.class,format)))output.addItem(new Device(info));
        }
        delay.setSelectedIndex(1);
        field(controls,"Audio input",input);field(controls,"Live output",output);field(controls,"Center mute delay",delay);
        controls.setPreferredSize(new Dimension(720,92));bottom.add(controls);
        JPanel footer=transparent(new BorderLayout(8,0));JPanel info=transparent(new GridLayout(2,1));
        info.add(status);info.add(detail);footer.add(info);footer.add(open,BorderLayout.EAST);bottom.add(footer,BorderLayout.SOUTH);
        words.addActionListener(e->edit());open.addActionListener(e->{
            try{folder.mkdirs();Desktop.getDesktop().open(folder);}catch(Exception ex){detail.setText(folder.getPath());}
        });
        panic.addActionListener(e->mute());
        action.addActionListener(e->{if(running)stopNow();else startNow();});
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("M"),"mute");
        root.getActionMap().put("mute",new AbstractAction(){public void actionPerformed(ActionEvent e){mute();}});
        refresh();detail.setText("On-device English recognition. Review before sharing.");
    }
    void edit(){
        JTextArea area=new JTextArea(prefs.get("list",Filter.WORDS),8,32);
        area.setLineWrap(true);area.setWrapStyleWord(true);area.setFont(new Font("Segoe UI",0,15));
        int choice=JOptionPane.showOptionDialog(this,new JScrollPane(area),"English words · Separate with spaces",0,1,null,
                new String[]{"Save","Restore defaults","Cancel"},"Save");
        if(choice==0&&!area.getText().trim().isEmpty())prefs.put("list",area.getText().trim());
        if(choice==1)prefs.remove("list");
    }
    void refresh(){
        for(int j=0;j<3;j++){
            tabs[j].setEnabled(!running);tabs[j].selected=j==mode;tabs[j].setForeground(j==mode?VIOLET:SUB);
        }
        action.setText(running?"Stop and save":new String[]{"Start live output","Start recording","Record primary display"}[mode]);
        title.setText(new String[]{"Live studio","Voice recorder","Screen recorder"}[mode]);
        tip.setText(new String[]{"Choose headphones or a virtual cable for OBS. Disable the original mic in OBS.",
            "Save your filtered microphone as a WAV file.","Capture your primary display and selected audio input to AVI."}[mode]);
        input.setEnabled(!running);output.setEnabled(!running&&mode==0);
        words.setEnabled(!running);delay.setEnabled(!running);panic.setVisible(running);
        panic.setText(muted?"Unmute (M)":"Mute now (M)");action.setEnabled(!stop);
    }
    void mute(){if(!running)return;muted=!muted;if(filter!=null)filter.mute=muted;refresh();}
    void stopNow(){stop=true;status.setText("Finishing buffered audio…");refresh();}
    void startNow(){
        final int ms=(delay.getSelectedIndex()+1)*1200;
        final Device mic=(Device)input.getSelectedItem(),sink=(Device)output.getSelectedItem();
        stop=muted=false;running=true;missed=cuts=0;refresh();status.setText("Loading speech model…");
        detail.setText("Wait for the timer before speaking.");
        new Thread(()->{
            String message;
            try{
                record(ms,mic,sink);
                message="Saved "+latest.getName()+"   ·   "+cuts+" cuts   ·   "+missed+" late";
            }catch(Exception|LinkageError e){message="Stopped. "+e.toString();e.printStackTrace();}
            final String done=message;
            SwingUtilities.invokeLater(()->{
                running=stop=muted=false;level=0;filter=null;refresh();
                status.setText(done);detail.setText(folder.getPath());
            });
        },"VoxAegis capture").start();
    }
    void record(int ms,Device micId,Device sinkId)throws Exception{
        folder.mkdirs();
        latest=new File(folder,"VoxAegis-"+System.currentTimeMillis()+(mode==2?".avi":".wav"));
        File app=new File(Studio.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParentFile();
        TargetDataLine mic=(TargetDataLine)micId.line(new DataLine.Info(TargetDataLine.class,format));
        SourceDataLine sink=mode==0?(SourceDataLine)sinkId.line(new DataLine.Info(SourceDataLine.class,format)):null;
        byte[] bytes=new byte[Filter.BLOCK*2];short[] data=new short[Filter.BLOCK];
        try(Model model=new Model(new File(app,"model").getPath());
            Wave wav=mode!=2?new Wave(latest):null;
            Screen video=mode==2?new Screen(latest):null;
            Filter live=new Filter(model,prefs.get("list",Filter.WORDS),ms,(pcm,n)->{
                if(video!=null)video.write(pcm,n);else wav.write(pcm,n);
                if(sink!=null){Wave.bytes(pcm,n,bytes);sink.write(bytes,0,n*2);}
            },(word,s,e,a,b,late)->{
                if(late)missed++;else cuts++;
                SwingUtilities.invokeLater(()->detail.setText(late?"Late match. Increase the delay.":word+"   ·   "+((e-s-a-b)/16)+" ms muted"));
            })){
            filter=live;live.mute=muted;
            mic.open(format,65536);
            if(sink!=null){sink.open(format,8192);sink.start();}
            mic.start();long samples=0;
            while(!stop){
                int n=mic.read(bytes,0,bytes.length);
                if(n!=bytes.length)throw new IOException("Input disconnected");
                for(int j=0;j<data.length;j++)data[j]=(short)((bytes[j*2]&255)|(bytes[j*2+1]<<8));
                if(video!=null)video.mark();
                level=Filter.level(data,data.length);live.accept(data,data.length);samples+=data.length;
                long seconds=samples/Filter.RATE;
                String text=String.format("%02d:%02d   ·   %d cuts   ·   %d late",seconds/60,seconds%60,cuts,missed);
                SwingUtilities.invokeLater(()->{if(!stop)status.setText(muted?"Output muted":text);});
            }
            mic.stop();live.finish();
            if(sink!=null)sink.drain();
        }finally{
            if(mic.isOpen())mic.close();
            if(sink!=null&&sink.isOpen())sink.close();
        }
    }
    public static void main(String[] args)throws Exception{
        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        SwingUtilities.invokeLater(()->new Studio().setVisible(true));
    }
}
