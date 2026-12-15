import java.io.File;
import java.nio.file.*;
import java.util.*;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.immutable.instruction.*;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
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
    static final String REFRESH="Ls9f;";
    static final String PREVIEW="Lorg/chromium/chrome/browser/bare/settings/BareToolbarPreviewPreference;";
    static final String VIEW="Landroid/view/View;", GROUP="Landroid/view/ViewGroup;", CANVAS="Landroid/graphics/Canvas;";
    static final String BRIDGE=HELP+"ToolbarBridge;";
    static final String REFRESH_HELP=HELP+"RefreshMotion;";
    static final String PREF_MANAGER="Lorg/chromium/base/shared_preferences/SharedPreferencesManager;";
    static final String REFRESH_ORIGINAL="bareSakugaOriginalRefreshing";
    static final String PREVIEW_ORIGINAL="bareSakugaOriginalBind";
    static final String PREF="Landroidx/preference/Preference;";
    static final String TAB="Lorg/chromium/chrome/browser/tasks/tab_management/TabGridView;";
    static final String ADDRESS="Lorg/chromium/chrome/browser/omnibox/LocationBarPhone;";
    static final String SLIDER=NS+"BareToolbarSwipeSlider;";
    static final String LOADING="Lorg/chromium/chrome/browser/toolbar/ToolbarProgressBar;";
    static final String COMPONENT=HELP+"ComponentMotion;";
    static final String RECTF="Landroid/graphics/RectF;";
    static final Set<String> OBSERVED=Set.of(PREF,TAB,ADDRESS,SLIDER,LOADING);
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
        verifyMotionApi(map);
        verifyComponents(map);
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


    static void staticPublic(Map<String,ClassDef> map,String owner,String signature) {
        Method m=lookup(map,owner,signature);
        if((m.getAccessFlags()&9)!=9)throw new IllegalStateException("Expected public static "+owner+" "+signature);
    }
    static void field(Map<String,ClassDef> map,String owner,String name,String type,int required,int forbidden) {
        ClassDef c=map.get(owner);
        if(c!=null)for(Field f:c.getFields())if(f.getName().equals(name)&&f.getType().equals(type)
                &&(f.getAccessFlags()&required)==required&&(f.getAccessFlags()&forbidden)==0)return;
        throw new IllegalStateException("Missing pinned field "+owner+" "+name+":"+type);
    }
    static boolean references(Method m,String ref) {
        if(m.getImplementation()==null)return false;
        for(Instruction i:m.getImplementation().getInstructions())if(i instanceof ReferenceInstruction &&
            ((ReferenceInstruction)i).getReference().toString().equals(ref))return true;
        return false;
    }
    static boolean literal(Method m,int value) {
        if(m.getImplementation()==null)return false;
        for(Instruction i:m.getImplementation().getInstructions())
            if(i instanceof NarrowLiteralInstruction && ((NarrowLiteralInstruction)i).getNarrowLiteral()==value)return true;
        return false;
    }
    static void verifyMotionApi(Map<String,ClassDef> map) {
        ClassDef c=map.get(REFRESH);
        if(c==null||!GROUP.equals(c.getSuperclass()))throw new IllegalStateException("Pinned swipe layout changed");
        for(String s:List.of("h(ZZ)V","d(Z)V","c(F)V","j()Z"))publicMethod(map,REFRESH,s);
        if(!references(lookup(map,REFRESH,"d(Z)V"),REFRESH+"->h(ZZ)V") ||
           !references(lookup(map,REFRESH,"h(ZZ)V"),REFRESH+"->s:Z"))
            throw new IllegalStateException("Refresh acceptance path changed");
        field(map,REFRESH,"y","Ln33;",1,8);
        field(map,REFRESH,"N","F",1,8);
        field(map,REFRESH,"t","F",1,8);
        field(map,REFRESH,"w","Z",1,8);
        field(map,REFRESH,"s","Z",1,8);
        String cursor="Ln33;";
        Set<String> seen=new HashSet<>();
        while(map.containsKey(cursor)&&seen.add(cursor))cursor=map.get(cursor).getSuperclass();
        if(!Set.of("Landroid/widget/ImageView;",VIEW,"Landroid/widget/FrameLayout;").contains(cursor))
            throw new IllegalStateException("Spinner no longer a compatible View: "+cursor);
        publicMethod(map,PREVIEW,"X("+VIEW+")V");
        field(map,PREVIEW,"g0",VIEW,1,8);
        staticPublic(map,"Ljb1;","a()[I");
        staticPublic(map,"Lib1;","b(I)Z");
        staticPublic(map,"Lib1;","c(I)Z");
        field(map,"Ljb1;","a","[I",9,16);
        field(map,"Lnz2;","a","Lb88;",9,0);
        publicMethod(map,"Lb88;","a(I)Ljava/lang/String;");
        staticPublic(map,PREF_MANAGER,"l(ILjava/lang/String;)V");
        Method assign=lookup(map,"Lwb1;","onClick(Landroid/content/DialogInterface;I)V");
        for(String r:List.of("Ljb1;->a()[I","Lib1;->b(I)Z","Lib1;->c(I)Z",
                "Lnz2;->a:Lb88;","Lb88;->a(I)Ljava/lang/String;",PREF_MANAGER+"->l(ILjava/lang/String;)V","Ljb1;->a:[I"))
            if(!references(assign,r))throw new IllegalStateException("Original toolbar swap reference changed: "+r);
        Method binder=lookup(map,"Lnb1;","a("+VIEW+"IIIZLorg/chromium/base/Callback;ILjava/lang/String;Lzb1;)V");
        for(int id:new int[]{2130772471,2130772470,2130772472,2130772461,2130772464})
            if(!literal(binder,id))throw new IllegalStateException("Toolbar preview resource changed: "+id);
        System.out.println("PASS: real pull threshold, refresh transition, preview IDs and Bare's original swap APIs");
    }
    static ImmutableMethodReference method(String owner,String name,String ret,String... params){
        return new ImmutableMethodReference(owner,name,List.of(params),ret);
    }
    static ImmutableFieldReference ref(String owner,String name,String type){
        return new ImmutableFieldReference(owner,name,type);
    }
    static ImmutableMethod withBody(Method m,int registers,List<Instruction> ins) {
        return new ImmutableMethod(m.getDefiningClass(),m.getName(),m.getParameters(),m.getReturnType(),
                m.getAccessFlags(),m.getAnnotations(),m.getHiddenApiRestrictions(),
                new ImmutableMethodImplementation(registers,ins,List.of(),List.of()));
    }
    static ImmutableMethod renameOriginal(Method m,String name) {
        if(m.getImplementation()==null||(m.getAccessFlags()&9)!=1)
            throw new IllegalStateException("Unexpected wrapped instance method "+key(m));
        for(Instruction i:m.getImplementation().getInstructions())
            if(i.getOpcode()==Opcode.INVOKE_SUPER || i.getOpcode()==Opcode.INVOKE_SUPER_RANGE)
                throw new IllegalStateException("Review inherited call before wrapping "+key(m));
        return new ImmutableMethod(m.getDefiningClass(),name,m.getParameters(),m.getReturnType(),
                0x1002,Set.of(),m.getHiddenApiRestrictions(),m.getImplementation());
    }
    static void addExpected(Map<String,Set<String>> expected,String owner,String name) {
        if(!expected.get(owner).add(name))throw new IllegalStateException("Unexpected existing hook "+owner+" "+name);
    }
    static ImmutableClassDef rewritten(ClassDef c,List<Method> methods) {
        return new ImmutableClassDef(c.getType(),c.getAccessFlags(),c.getSuperclass(),
                c.getInterfaces(),c.getSourceFile(),c.getAnnotations(),c.getFields(),methods);
    }
    static ClassDef withRefresh(ClassDef c,Map<String,Set<String>> expected) {
        List<Method> methods=new ArrayList<>();
        int changed=0;
        for(Method m:c.getMethods()){
            if(!key(m).equals("h(ZZ)V")){methods.add(m);continue;}
            methods.add(renameOriginal(m,REFRESH_ORIGINAL));
            // v0 remembers old state; p0,p1,p2 stay unchanged across the original call.
            List<Instruction> body=List.of(
                new ImmutableInstruction22c(Opcode.IGET_BOOLEAN,0,1,ref(REFRESH,"s","Z")),
                new ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE,1,3,method(REFRESH,REFRESH_ORIGINAL,"V","Z","Z")),
                new ImmutableInstruction35c(Opcode.INVOKE_STATIC,4,1,0,2,3,0,
                        method(REFRESH_HELP,"accepted","V",GROUP,"Z","Z","Z")),
                new ImmutableInstruction10x(Opcode.RETURN_VOID));
            methods.add(withBody(m,4,body));changed++;
        }
        if(changed!=1)throw new IllegalStateException("Expected one refresh transition");
        addExpected(expected,REFRESH,REFRESH_ORIGINAL+"(ZZ)V");
        addExpected(expected,REFRESH,"dispatchDraw("+CANVAS+")V");
        addExpected(expected,REFRESH,"onDetachedFromWindow()V");
        List<Instruction> draw=List.of(
            new ImmutableInstruction12x(Opcode.MOVE_OBJECT,0,7),
            new ImmutableInstruction12x(Opcode.MOVE_OBJECT,1,8),
            new ImmutableInstruction22c(Opcode.IGET_OBJECT,2,0,ref(REFRESH,"y","Ln33;")),
            new ImmutableInstruction22c(Opcode.IGET,3,0,ref(REFRESH,"N","F")),
            new ImmutableInstruction22c(Opcode.IGET,4,0,ref(REFRESH,"t","F")),
            new ImmutableInstruction22c(Opcode.IGET_BOOLEAN,5,0,ref(REFRESH,"w","Z")),
            new ImmutableInstruction22c(Opcode.IGET_BOOLEAN,6,0,ref(REFRESH,"s","Z")),
            new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,7,
                    method(REFRESH_HELP,"before","V",GROUP,CANVAS,VIEW,"F","F","Z","Z")),
            new ImmutableInstruction3rc(Opcode.INVOKE_SUPER_RANGE,7,2,method(GROUP,"dispatchDraw","V",CANVAS)),
            new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,3,method(REFRESH_HELP,"after","V",GROUP,CANVAS,VIEW)),
            new ImmutableInstruction10x(Opcode.RETURN_VOID));
        methods.add(new ImmutableMethod(REFRESH,"dispatchDraw",
            List.of(new ImmutableMethodParameter(CANVAS,Set.of(),null)),"V",4,Set.of(),Set.of(),
            new ImmutableMethodImplementation(9,draw,List.of(),List.of())));
        List<Instruction> detach=List.of(
            new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,1,method(REFRESH_HELP,"detach","V",GROUP)),
            new ImmutableInstruction3rc(Opcode.INVOKE_SUPER_RANGE,0,1,method(GROUP,"onDetachedFromWindow","V")),
            new ImmutableInstruction10x(Opcode.RETURN_VOID));
        methods.add(new ImmutableMethod(REFRESH,"onDetachedFromWindow",List.of(),"V",4,Set.of(),Set.of(),
            new ImmutableMethodImplementation(1,detach,List.of(),List.of())));
        System.out.println("Patched real native SwipeRefreshLayout: original acceptance, liquid stretch and splash");
        return rewritten(c,methods);
    }
    static ClassDef withPreview(ClassDef c,Map<String,Set<String>> expected) {
        List<Method> methods=new ArrayList<>();
        int changed=0;
        for(Method m:c.getMethods()){
            if(!key(m).equals("X("+VIEW+")V")){methods.add(m);continue;}
            methods.add(renameOriginal(m,PREVIEW_ORIGINAL));
            methods.add(withBody(m,2,List.of(
                new ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE,0,2,method(PREVIEW,PREVIEW_ORIGINAL,"V",VIEW)),
                new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,2,method(HELP+"ToolbarReorder;","install","V",PREVIEW,VIEW)),
                new ImmutableInstruction10x(Opcode.RETURN_VOID))));
            changed++;
        }
        if(changed!=1)throw new IllegalStateException("Expected one toolbar preview bind");
        addExpected(expected,PREVIEW,PREVIEW_ORIGINAL+"("+VIEW+")V");
        System.out.println("Patched real toolbar settings preview: local drag/swap, original click choices retained");
        return rewritten(c,methods);
    }
    static ClassDef withBridge(ClassDef c) {
        List<Method> methods=new ArrayList<>();
        Set<String> replaced=new HashSet<>();
        for(Method m:c.getMethods()){
            String signature=key(m);List<Instruction> ins;int regs;
            switch(signature){
            case "actions()[I":
                regs=1;ins=List.of(
                    new ImmutableInstruction35c(Opcode.INVOKE_STATIC,0,0,0,0,0,0,method("Ljb1;","a","[I")),
                    new ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT,0),
                    new ImmutableInstruction11x(Opcode.RETURN_OBJECT,0));break;
            case "slotAllowed(I)Z":
            case "actionAllowed(I)Z":
                regs=1;ins=List.of(
                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,1,method("Lib1;",signature.startsWith("slot")?"b":"c","Z","I")),
                    new ImmutableInstruction11x(Opcode.MOVE_RESULT,0),
                    new ImmutableInstruction11x(Opcode.RETURN,0));break;
            case "key(I)Ljava/lang/String;":
                regs=2;ins=List.of(
                    new ImmutableInstruction21c(Opcode.SGET_OBJECT,0,ref("Lnz2;","a","Lb88;")),
                    new ImmutableInstruction3rc(Opcode.INVOKE_VIRTUAL_RANGE,0,2,method("Lb88;","a","Ljava/lang/String;","I")),
                    new ImmutableInstruction11x(Opcode.MOVE_RESULT_OBJECT,0),
                    new ImmutableInstruction11x(Opcode.RETURN_OBJECT,0));break;
            case "writeSwap(ILjava/lang/String;ILjava/lang/String;)V":
                regs=5;ins=List.of(
                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,1,2,method(PREF_MANAGER,"l","V","I","Ljava/lang/String;")),
                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,3,2,method(PREF_MANAGER,"l","V","I","Ljava/lang/String;")),
                    new ImmutableInstruction11n(Opcode.CONST_4,0,0),
                    new ImmutableInstruction21c(Opcode.SPUT_OBJECT,0,ref("Ljb1;","a","[I")),
                    new ImmutableInstruction10x(Opcode.RETURN_VOID));break;
            default:methods.add(m);continue;
            }
            if((m.getAccessFlags()&8)==0)throw new IllegalStateException("Bridge unexpectedly nonstatic "+signature);
            methods.add(withBody(m,regs,ins));replaced.add(signature);
        }
        if(replaced.size()!=5)throw new IllegalStateException("Bridge method count "+replaced);
        System.out.println("PASS: linked five direct calls to original Bare toolbar APIs; no reflection");
        return rewritten(c,methods);
    }


    static void verifyComponents(Map<String,ClassDef> map){
        Method pref=lookup(map,PREF,"t(Lr4c;)V");
        if(!references(pref,"Lfsc;->q:"+VIEW))throw new IllegalStateException("Preference holder root changed");
        field(map,"Lfsc;","q",VIEW,1,8);
        publicMethod(map,TAB,"onAttachedToWindow()V");
        publicMethod(map,ADDRESS,"onFinishInflate()V");
        publicMethod(map,SLIDER,"onDraw("+CANVAS+")V");
        field(map,SLIDER,"v","F",1,8);
        field(map,SLIDER,"r",RECTF,1,8);
        publicMethod(map,LOADING,"draw("+CANVAS+")V");
        field(map,LOADING,"x","F",1,8);
        System.out.println("PASS: exact native settings root, tab/omnibox lifecycle, swipe slider and progress view");
    }
    static ImmutableMethod renameViewOriginal(Method m,String name){
        if(m.getImplementation()==null||(m.getAccessFlags()&9)!=1)
            throw new IllegalStateException("Unexpected observed method "+key(m));
        // Super calls resolve relative to the defining class, which is unchanged.
        // Only the original matching view lifecycle/draw method is permitted.
        for(Instruction i:m.getImplementation().getInstructions())
            if(i.getOpcode()==Opcode.INVOKE_SUPER||i.getOpcode()==Opcode.INVOKE_SUPER_RANGE){
                if(!(i instanceof ReferenceInstruction)||
                   !((ReferenceInstruction)i).getReference().toString().endsWith("->"+key(m)))
                    throw new IllegalStateException("Unexpected inherited call in "+key(m));
            }
        return new ImmutableMethod(m.getDefiningClass(),name,m.getParameters(),m.getReturnType(),
                0x1002,Set.of(),m.getHiddenApiRestrictions(),m.getImplementation());
    }
    static ClassDef withObserved(ClassDef c,Map<String,Set<String>> expected){
        String owner=c.getType(),original="bareSakugaOriginalObserved",sig;
        if(owner.equals(PREF))sig="t(Lr4c;)V";
        else if(owner.equals(TAB))sig="onAttachedToWindow()V";
        else if(owner.equals(ADDRESS))sig="onFinishInflate()V";
        else if(owner.equals(SLIDER))sig="onDraw("+CANVAS+")V";
        else if(owner.equals(LOADING))sig="draw("+CANVAS+")V";
        else throw new IllegalStateException("Not an observed native control "+owner);
        int count=0;List<Method> methods=new ArrayList<>();
        for(Method m:c.getMethods()){
            if(!key(m).equals(sig)){methods.add(m);continue;}
            methods.add(owner.equals(PREF)?renameOriginal(m,original):renameViewOriginal(m,original));
            List<Instruction> ins;int regs;
            if(owner.equals(PREF)){
                regs=3;ins=List.of(
                    new ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE,1,2,method(owner,original,"V","Lr4c;")),
                    new ImmutableInstruction22c(Opcode.IGET_OBJECT,0,2,ref("Lfsc;","q",VIEW)),
                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,2,method(COMPONENT,"bindPreference","V",VIEW,"Ljava/lang/Object;")),
                    new ImmutableInstruction10x(Opcode.RETURN_VOID));
            }else if(owner.equals(TAB)||owner.equals(ADDRESS)){
                regs=1;ins=List.of(
                    new ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE,0,1,method(owner,original,"V")),
                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,1,method(COMPONENT,owner.equals(TAB)?"bindTab":"bindAddress","V",VIEW)),
                    new ImmutableInstruction10x(Opcode.RETURN_VOID));
            }else{
                boolean progress=owner.equals(LOADING);
                regs=5;ins=List.of(
                    new ImmutableInstruction3rc(Opcode.INVOKE_DIRECT_RANGE,3,2,method(owner,original,"V",CANVAS)),
                    new ImmutableInstruction12x(Opcode.MOVE_OBJECT,0,3),
                    new ImmutableInstruction12x(Opcode.MOVE_OBJECT,1,4),
                    new ImmutableInstruction22c(Opcode.IGET,2,3,ref(owner,progress?"x":"v","F")),
                    progress?new ImmutableInstruction11n(Opcode.CONST_4,3,0):
                        new ImmutableInstruction22c(Opcode.IGET_OBJECT,3,3,ref(owner,"r",RECTF)),
                    new ImmutableInstruction11n(Opcode.CONST_4,4,progress?1:0),
                    new ImmutableInstruction3rc(Opcode.INVOKE_STATIC_RANGE,0,5,method(COMPONENT,"drawTrack","V",VIEW,CANVAS,"F",RECTF,"Z")),
                    new ImmutableInstruction10x(Opcode.RETURN_VOID));
            }
            methods.add(withBody(m,regs,ins));count++;
        }
        if(count!=1)throw new IllegalStateException("Expected exact component method "+owner+" "+sig);
        addExpected(expected,owner,original+sig.substring(sig.indexOf('(')));
        System.out.println("Patched component-specific real native "+owner+" "+sig);
        return rewritten(c,methods);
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
        int appearanceCount=0,refreshCount=0,previewCount=0,bridgeCount=0;
        Set<String> observed=new HashSet<>();
        for(ClassDef c:main.getClasses()) {
            if(c.getType().equals(APPEARANCE)){p2.internClass(withAppearance(c,expected));appearanceCount++;continue;}
            if(c.getType().equals(REFRESH)){p2.internClass(withRefresh(c,expected));refreshCount++;continue;}
            if(c.getType().equals(PREVIEW)){p2.internClass(withPreview(c,expected));previewCount++;continue;}
            if(OBSERVED.contains(c.getType())){p2.internClass(withObserved(c,expected));observed.add(c.getType());continue;}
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
            else if(c.getType().equals(REFRESH)){p2.internClass(withRefresh(c,expected));refreshCount++;}
            else if(c.getType().equals(PREVIEW)){p2.internClass(withPreview(c,expected));previewCount++;}
            else if(OBSERVED.contains(c.getType())){p2.internClass(withObserved(c,expected));observed.add(c.getType());}
            else p2.internClass(c);
        }
        if(!observed.equals(OBSERVED))throw new IllegalStateException("Missing native controls: "+observed);
        if(refreshCount!=1||previewCount!=1)throw new IllegalStateException("Expected exact refresh and preview classes");
        if(appearanceCount!=1)throw new IllegalStateException("Expected one Appearance class");
        int added=0;
        for(ClassDef c:helper.getClasses()) {
            if(c.getType().equals(TEMPLATE))continue;
            if(!c.getType().startsWith(HELP)||expected.containsKey(c.getType()))
                throw new IllegalStateException("Unexpected helper class "+c.getType());
            if(c.getType().equals(BRIDGE)){p2.internClass(withBridge(c));bridgeCount++;}else p2.internClass(c);
            Set<String> keys=new TreeSet<>();for(Method m:c.getMethods())keys.add(key(m));
            expected.put(c.getType(),keys);added++;
        }
        if(bridgeCount!=1)throw new IllegalStateException("Expected exactly one linked toolbar bridge");
        if(added<1)throw new IllegalStateException("No helper classes");
        Path out=Paths.get(args[3]);Files.createDirectories(out);
        p1.writeTo(new FileDataStore(out.resolve("classes.dex").toFile()));
        p2.writeTo(new FileDataStore(out.resolve("classes2.dex").toFile()));
        DexFile a=DexFileFactory.loadDexFile(out.resolve("classes.dex").toFile(),null);
        DexFile b=DexFileFactory.loadDexFile(out.resolve("classes2.dex").toFile(),null);
        if(!inventory(a,b).equals(expected))throw new IllegalStateException("DEX class/method inventory changed unexpectedly");
        System.out.println("PASS: preserved original classes and methods; native toolbar, Appearance, refresh and reorder hooks, "+added+" helper classes added");
    }
}
