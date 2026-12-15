import java.io.File;
import java.nio.file.*;
import java.util.*;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.immutable.*;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;

/** Pin to official Bare 2.0.10. Add native Android draw/feedback hooks to
 * real browser chrome. Move the two exact classes to secondary dex because
 * the upstream main dex already has 65,536 method references. */
public final class PatchDex {
    static final String NS="Lorg/chromium/chrome/browser/ui/bottombar/";
    static final String HELP="Ldev/baresakuga/nativechrome/";
    static final String TEMPLATE=HELP+"HookTemplate;";
    static final Set<String> TARGETS=Set.of(NS+"BottomBarButtonContainer;",NS+"BottomBarAppMenu;");
    static final Set<String> HOOKS=Set.of("dispatchDraw(Landroid/graphics/Canvas;)V",
            "dispatchTouchEvent(Landroid/view/MotionEvent;)Z","onDetachedFromWindow()V");
    static String key(Method m) {
        return m.getName()+"("+String.join("",m.getParameterTypes())+")"+m.getReturnType();
    }
    static Map<String,Set<String>> inventory(DexFile... files) {
        Map<String,Set<String>> map=new TreeMap<>();
        for(DexFile f:files) for(ClassDef c:f.getClasses()) {
            Set<String> methods=new TreeSet<>();
            for(Method m:c.getMethods())methods.add(key(m));
            if(map.put(c.getType(),methods)!=null)throw new IllegalStateException("Duplicate class: "+c.getType());
        }
        return map;
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=4)throw new IllegalArgumentException("main.dex second.dex helper.dex output-dir");
        DexFile main=DexFileFactory.loadDexFile(args[0],null);
        DexFile second=DexFileFactory.loadDexFile(args[1],null);
        DexFile helper=DexFileFactory.loadDexFile(args[2],null);
        Map<String,Set<String>> expected=inventory(main,second);
        ClassDef template=helper.getClasses().stream().filter(c->c.getType().equals(TEMPLATE)).findFirst().orElseThrow();
        if(!"Landroid/widget/FrameLayout;".equals(template.getSuperclass()))throw new IllegalStateException("Bad template superclass");
        List<Method> hooks=new ArrayList<>();
        for(Method m:template.getMethods())if(HOOKS.contains(key(m)))hooks.add(m);
        if(hooks.size()!=3)throw new IllegalStateException("Missing hook methods");
        DexPool p1=new DexPool(main.getOpcodes()),p2=new DexPool(second.getOpcodes());
        Set<String> moved=new HashSet<>();
        for(ClassDef c:main.getClasses()) {
            if(!TARGETS.contains(c.getType())){p1.internClass(c);continue;}
            if(!template.getSuperclass().equals(c.getSuperclass()))throw new IllegalStateException("Target superclass mismatch: "+c.getType());
            if(!Collections.disjoint(expected.get(c.getType()),HOOKS))throw new IllegalStateException("Upstream hooks now exist");
            List<Method> methods=new ArrayList<>();
            for(Method m:c.getMethods())methods.add(m);
            for(Method m:hooks)methods.add(new ImmutableMethod(c.getType(),m.getName(),
                    m.getParameters(),m.getReturnType(),m.getAccessFlags(),m.getAnnotations(),
                    m.getHiddenApiRestrictions(),m.getImplementation()));
            ClassDef patched=new ImmutableClassDef(c.getType(),c.getAccessFlags(),c.getSuperclass(),
                    c.getInterfaces(),c.getSourceFile(),c.getAnnotations(),c.getFields(),methods);
            p2.internClass(patched);moved.add(c.getType());expected.get(c.getType()).addAll(HOOKS);
            System.out.println("Patched real native view: "+c.getType());
        }
        if(!moved.equals(TARGETS))throw new IllegalStateException("Missing targets: "+moved);
        for(ClassDef c:second.getClasses())p2.internClass(c);
        int added=0;
        for(ClassDef c:helper.getClasses()) {
            if(c.getType().equals(TEMPLATE))continue;
            if(!c.getType().startsWith(HELP)||expected.containsKey(c.getType()))
                throw new IllegalStateException("Unexpected helper class "+c.getType());
            p2.internClass(c);Set<String> keys=new TreeSet<>();for(Method m:c.getMethods())keys.add(key(m));
            expected.put(c.getType(),keys);added++;
        }
        if(added<1)throw new IllegalStateException("No helper classes");
        Path out=Paths.get(args[3]);Files.createDirectories(out);
        p1.writeTo(new FileDataStore(out.resolve("classes.dex").toFile()));
        p2.writeTo(new FileDataStore(out.resolve("classes2.dex").toFile()));
        DexFile a=DexFileFactory.loadDexFile(out.resolve("classes.dex").toFile(),null);
        DexFile b=DexFileFactory.loadDexFile(out.resolve("classes2.dex").toFile(),null);
        if(!inventory(a,b).equals(expected))throw new IllegalStateException("DEX class/method inventory changed unexpectedly");
        System.out.println("PASS: preserved original classes and methods; 6 native hooks, "+added+" helper classes added");
    }
}
