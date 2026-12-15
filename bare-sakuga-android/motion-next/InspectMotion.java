import java.util.*;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.*;

public final class InspectMotion {
    static String key(Method m) {
        return m.getName()+"("+String.join("",m.getParameterTypes())+")"+m.getReturnType();
    }
    static boolean refers(Method m,String s) {
        if(m.getImplementation()==null)return false;
        for(Instruction i:m.getImplementation().getInstructions())
            if(i instanceof ReferenceInstruction && ((ReferenceInstruction)i).getReference().toString().contains(s))return true;
        return false;
    }
    static void detail(ClassDef c,Method m,boolean body) {
        System.out.println("  METHOD "+key(m)+" flags="+m.getAccessFlags()+" regs="+(m.getImplementation()==null?-1:m.getImplementation().getRegisterCount()));
        if(body && m.getImplementation()!=null) {
            int pc=0;
            for(Instruction i:m.getImplementation().getInstructions()){
                String operands="";
                if(i instanceof FiveRegisterInstruction){FiveRegisterInstruction r=(FiveRegisterInstruction)i;operands=" r="+r.getRegisterCount()+":"+r.getRegisterC()+","+r.getRegisterD()+","+r.getRegisterE()+","+r.getRegisterF()+","+r.getRegisterG();}
                else if(i instanceof RegisterRangeInstruction){RegisterRangeInstruction r=(RegisterRangeInstruction)i;operands=" r="+r.getStartRegister()+"+"+r.getRegisterCount();}
                else if(i instanceof ThreeRegisterInstruction){ThreeRegisterInstruction r=(ThreeRegisterInstruction)i;operands=" r="+r.getRegisterA()+","+r.getRegisterB()+","+r.getRegisterC();}
                else if(i instanceof TwoRegisterInstruction){TwoRegisterInstruction r=(TwoRegisterInstruction)i;operands=" r="+r.getRegisterA()+","+r.getRegisterB();}
                else if(i instanceof OneRegisterInstruction){operands=" r="+((OneRegisterInstruction)i).getRegisterA();}
                if(i instanceof NarrowLiteralInstruction)operands+=" lit="+((NarrowLiteralInstruction)i).getNarrowLiteral();
                if(i instanceof OffsetInstruction)operands+=" target="+(pc+((OffsetInstruction)i).getCodeOffset());
                if(i instanceof ReferenceInstruction)operands+=" ref="+((ReferenceInstruction)i).getReference();
                System.out.println("    "+pc+" "+i.getOpcode()+operands);pc+=i.getCodeUnits();
            }
        }
    }
    public static void main(String[] args)throws Exception {
        Map<String,ClassDef> all=new TreeMap<>();
        for(String arg:args)for(ClassDef c:DexFileFactory.loadDexFile(arg,null).getClasses())all.put(c.getType(),c);
        for(ClassDef c:all.values()){
            boolean refresh=false;
            // The pinned Chromium SwipeRefreshLayout is a direct ViewGroup subclass.
            if("Landroid/view/ViewGroup;".equals(c.getSuperclass())){
                int moves=0,anim=0;
                for(Method m:c.getMethods()){
                    if(refers(m,"->offsetTopAndBottom(I)V"))moves++;
                    if(refers(m,"->startAnimation(Landroid/view/animation/Animation;)V"))anim++;
                }
                refresh=moves>=1&&anim>=2;
            }
            boolean preview=c.getType().endsWith("/BareToolbarPreviewPreference;")||c.getType().endsWith("/BareToolbarSettingsFragment;")||Set.of("Ljb1;","Lnb1;","Ltb1;").contains(c.getType());
            if(!preview) {
                // Locate the original assign/swap callback by actual references to both settings and layout resolution.
                boolean referencesSettings=false,referencesLayout=false;
                for(Method m:c.getMethods()){
                    referencesSettings |= refers(m,"BareToolbarSettingsFragment;");
                    referencesLayout |= refers(m,"Ljb1;");
                }
                preview=referencesSettings && referencesLayout;
            }
            boolean views=c.getType().contains("/bottombar/")||c.getType().endsWith("/ToolbarPhone;")||c.getType().endsWith("/LocationBarPhone;")||c.getType().endsWith("/UrlBar;");
            boolean other=c.getType().equals("Lr4c;")||c.getType().equals("Landroidx/preference/Preference;")||c.getType().contains("TabGridView;")||c.getType().contains("TabListRecyclerView;")||c.getType().contains("TabSwitcherButton;")||c.getType().contains("ToolbarProgressBar;")||c.getType().contains("AppMenuItemView;")||c.getType().contains("UrlBar;")||c.getType().contains("BareToolbarSwipeSlider;");
            if(!refresh&&!preview&&!views&&!other)continue;
            System.out.println("CLASS "+c.getType()+" extends "+c.getSuperclass()+" flags="+c.getAccessFlags()+" refresh="+refresh+" preview="+preview);
            if(other)for(Field f:c.getFields())System.out.println("  FIELD "+f.getName()+":"+f.getType()+" flags="+f.getAccessFlags());
            for(Method m:c.getMethods()){
                String sig=key(m);
                boolean body=other && (sig.contains("(Lr4c;)V")||sig.contains("onDraw(")||sig.contains("dispatchDraw(")||sig.contains("onTouchEvent(")||sig.contains("setProgress(")||sig.contains("setTabCount(")) || false&&(sig.endsWith("(ZZ)V")||sig.endsWith("(F)V")||sig.endsWith("(Z)V")||sig.endsWith("()Z")||refers(m,"->offsetTopAndBottom(I)V"));
                detail(c,m,body);
            }
        }
    }
}
