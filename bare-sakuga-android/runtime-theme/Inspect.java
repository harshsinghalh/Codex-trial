import java.util.*;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.*;
import com.android.tools.smali.dexlib2.iface.reference.*;

public final class Inspect {
  public static void main(String[] args)throws Exception {
    Map<String,ClassDef> all=new TreeMap<>();
    for(String arg:args)for(ClassDef c:DexFileFactory.loadDexFile(arg,null).getClasses())all.put(c.getType(),c);
    Set<String> roots=new TreeSet<>();
    for(String n:all.keySet())if(n.contains("AppearanceSettingsFragment;")||n.contains("ChromeBaseSettingsFragment;")||n.contains("PreferenceFragmentCompat;")||n.equals("Landroidx/preference/Preference;")||n.equals("Landroidx/preference/PreferenceScreen;")||n.equals("Landroidx/preference/ListPreference;")||n.equals("Landroidx/preference/PreferenceGroup;")||n.contains("SwipeRefreshLayout;")||n.contains("BareToolbarPreviewPreference;")||n.contains("BareToolbarPrefs;")||n.contains("BottomBarButtonContainer;")||n.contains("BottomBarAppMenu;"))roots.add(n);
    for(String root:new ArrayList<>(roots)){ClassDef c=all.get(root);while(c!=null&&c.getSuperclass()!=null&&roots.add(c.getSuperclass()))c=all.get(c.getSuperclass());}
    for(String name:roots){
      ClassDef c=all.get(name);if(c==null)continue;
      System.out.println("CLASS "+name+" extends "+c.getSuperclass()+" implements "+c.getInterfaces()+" flags="+c.getAccessFlags());
      for(Method m:c.getMethods()){
        String k=m.getName()+"("+String.join("",m.getParameterTypes())+")"+m.getReturnType();
        System.out.println("  METHOD "+k+" flags="+m.getAccessFlags()+" registers="+(m.getImplementation()==null?"none":m.getImplementation().getRegisterCount()));
        if(m.getImplementation()!=null && ((name.contains("AppearanceSettingsFragment;") && m.getName().equals("M1")) || (name.equals("Landroidx/preference/Preference;") && Set.of("R","O","u","I","J","D","M","C").contains(m.getName())) || (name.equals("La4c;") && Set.of("X","c0","b0","Y").contains(m.getName())) || (name.equals("Lx3c;") && m.getName().equals("K1"))))for(Instruction ins:m.getImplementation().getInstructions())if(ins instanceof ReferenceInstruction)System.out.println("    "+ins.getOpcode()+" "+((ReferenceInstruction)ins).getReference());
      }
    }
  }
}
