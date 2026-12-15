import java.io.File;
import java.nio.file.*;
import java.util.*;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.immutable.instruction.*;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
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
    static final String APPEARANCE="Lorg/chromium/chrome/browser/appearance/settings/AppearanceSettingsFragment;";
    static final String PREF="Landroidx/preference/Preference;";
    static final String SCREEN="Landroidx/preference/PreferenceScreen;";
    static final String INIT_KEY="M1(Ljava/lang/String;Landroid/os/Bundle;)V";
    static final String ORIGINAL="bareSakugaOriginalCreatePreferences";
    static final List<String> INIT_PARAMS=List.of("Ljava/lang/String;","Landroid/os/Bundle;");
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

    static Method lookup(Map<String,ClassDef> map,String owner,String signature) {
        for(ClassDef c=map.get(owner);c!=null;c=map.get(c.getSuperclass())) {
            for(Method m:c.getMethods()) if(key(m).equals(signature)) return m;
        }
        throw new IllegalStateException("Missing pinned method "+owner+" "+signature);
    }
    static void publicMethod(Map<String,ClassDef> map,String owner,String signature) {
        Method m=lookup(map,owner,signature);
        if((m.getAccessFlags()&1)==0)throw new IllegalStateException("Inaccessible pinned method "+owner+" "+signature);
    }
    static void verifyApi(DexFile main,DexFile second) {
        Map<String,ClassDef> map=new HashMap<>();
        for(DexFile f:List.of(main,second))for(ClassDef c:f.getClasses())map.put(c.getType(),c);
        publicMethod(map,APPEARANCE,INIT_KEY);
        publicMethod(map,APPEARANCE,"F0()Landroid/content/Context;");
        publicMethod(map,APPEARANCE,"K1()"+SCREEN);
        publicMethod(map,SCREEN,"Y(Ljava/lang/CharSequence;)"+PREF);
        publicMethod(map,SCREEN,"X("+PREF+")V");
        for(String s:List.of("<init>(Landroid/content/Context;Landroid/util/AttributeSet;)V",
            "I(Ljava/lang/String;)V","J(I)V","R(Ljava/lang/CharSequence;)V",
            "O(Ljava/lang/CharSequence;)V","u()V"))publicMethod(map,PREF,s);
        if((lookup(map,PREF,"u()V").getAccessFlags()&16)!=0)
            throw new IllegalStateException("Preference click method is final");
        System.out.println("PASS: exact native Appearance and AndroidX Preference signatures");
    }
    static ClassDef withAppearance(ClassDef c,Map<String,Set<String>> expected) {
        List<Method> methods=new ArrayList<>();
        int changed=0;
        for(Method m:c.getMethods()){
            if(!key(m).equals(INIT_KEY)){methods.add(m);continue;}
            if(m.getImplementation()==null || (m.getAccessFlags()&9)!=1)
                throw new IllegalStateException("Unexpected native Appearance lifecycle");
            for(Instruction i:m.getImplementation().getInstructions())
                if(i.getOpcode()==Opcode.INVOKE_SUPER || i.getOpcode()==Opcode.INVOKE_SUPER_RANGE)
                    throw new IllegalStateException("Review inherited call before wrapping Appearance method");
            methods.add(new ImmutableMethod(c.getType(),ORIGINAL,m.getParameters(),"V",
                    0x1002,Set.of(),m.getHiddenApiRestrictions(),m.getImplementation()));
            List<Instruction> body=List.of(
                    new ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE,0,3,
                            new ImmutableMethodReference(APPEARANCE,ORIGINAL,INIT_PARAMS,"V")),
                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,1,
                            new ImmutableMethodReference(HELP+"SakugaStyle;","install",List.of(APPEARANCE),"V")),
                    new ImmutableInstruction10x(Opcode.RETURN_VOID));
            methods.add(new ImmutableMethod(c.getType(),m.getName(),m.getParameters(),"V",
                    m.getAccessFlags(),m.getAnnotations(),m.getHiddenApiRestrictions(),
                    new ImmutableMethodImplementation(3,body,List.of(),List.of())));
            changed++;
        }
        if(changed!=1)throw new IllegalStateException("Appearance lifecycle count "+changed);
        if(!expected.get(c.getType()).add(ORIGINAL+"(Ljava/lang/String;Landroid/os/Bundle;)V"))
            throw new IllegalStateException("Appearance wrapper collision");
        System.out.println("Patched real Appearance settings; original lifecycle retained");
        return new ImmutableClassDef(c.getType(),c.getAccessFlags(),c.getSuperclass(),
                c.getInterfaces(),c.getSourceFile(),c.getAnnotations(),c.getFields(),methods);
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=4)throw new IllegalArgumentException("main.dex second.dex helper.dex output-dir");
        DexFile main=DexFileFactory.loadDexFile(args[0],null);
        DexFile second=DexFileFactory.loadDexFile(args[1],null);
        DexFile helper=DexFileFactory.loadDexFile(args[2],null);
        Map<String,Set<String>> expected=inventory(main,second);
        verifyApi(main,second);
        ClassDef template=helper.getClasses().stream().filter(c->c.getType().equals(TEMPLATE)).findFirst().orElseThrow();
        if(!"Landroid/widget/FrameLayout;".equals(template.getSuperclass()))throw new IllegalStateException("Bad template superclass");
        List<Method> hooks=new ArrayList<>();
        for(Method m:template.getMethods())if(HOOKS.contains(key(m)))hooks.add(m);
        if(hooks.size()!=3)throw new IllegalStateException("Missing hook methods");
        DexPool p1=new DexPool(main.getOpcodes()),p2=new DexPool(second.getOpcodes());
        Set<String> moved=new HashSet<>();
        int appearanceCount=0;
        for(ClassDef c:main.getClasses()) {
            if(c.getType().equals(APPEARANCE)){p2.internClass(withAppearance(c,expected));appearanceCount++;continue;}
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
        for(ClassDef c:second.getClasses()){
            if(c.getType().equals(APPEARANCE)){p2.internClass(withAppearance(c,expected));appearanceCount++;}
            else p2.internClass(c);
        }
        if(appearanceCount!=1)throw new IllegalStateException("Expected one Appearance class");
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
        System.out.println("PASS: preserved original classes and methods; 6 native toolbar hooks, 1 Appearance lifecycle wrapper, "+added+" helper classes added");
    }
}
