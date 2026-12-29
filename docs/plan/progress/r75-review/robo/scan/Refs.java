import java.io.*; import java.util.*; import java.util.zip.*; import org.objectweb.asm.*;
public class Refs { public static void main(String[] a) throws Exception { TreeMap<String,TreeSet<String>> out=new TreeMap<>();
 for (String j : a) try (ZipFile z=new ZipFile(j)) { for (Enumeration<? extends ZipEntry> e=z.entries(); e.hasMoreElements();) { ZipEntry ze=e.nextElement(); if(!ze.getName().endsWith(".class")) continue;
  byte[] b; try(InputStream in=z.getInputStream(ze)){ b=in.readAllBytes(); }
  final String[] me={null};
  try { new ClassReader(b).accept(new ClassVisitor(Opcodes.ASM9){
   void add(String c,String m){ if(c!=null && c.startsWith("androidx/")) out.computeIfAbsent(c,k->new TreeSet<>()).add(m+"   <- "+me[0]); }
   void desc(String d){ if(d==null) return; int i=0; while((i=d.indexOf("Landroidx/",i))>=0){ int k=d.indexOf(';',i); add(d.substring(i+1,k),"(type)"); i=k; } }
   public void visit(int v,int ac,String n,String s,String sup,String[] itf){ me[0]=n; add(sup,"SUPER"); for(String x:itf) add(x,"IMPLEMENTS"); }
   public FieldVisitor visitField(int ac,String n,String d,String s,Object v){ desc(d); return null; }
   public MethodVisitor visitMethod(int ac,String n,String d,String s,String[] ex){ desc(d); if(ex!=null) for(String x:ex) add(x,"THROWS"); return new MethodVisitor(Opcodes.ASM9){
     public void visitMethodInsn(int o,String ow,String nn,String dd,boolean itf){ add(ow,(o==Opcodes.INVOKESTATIC?"static ":itf?"itf ":"")+nn+dd); desc(dd);}
     public void visitFieldInsn(int o,String ow,String nn,String dd){ add(ow,"field "+nn+" "+dd); desc(dd);}
     public void visitTypeInsn(int o,String t){ add(t,"type"+o);} public void visitLdcInsn(Object v){ if(v instanceof Type) desc(((Type)v).getDescriptor()); }
     public void visitTryCatchBlock(Label x,Label y,Label h,String t){ add(t,"CATCH"); } }; }
  },0);} catch(RuntimeException ex){ }
 } }
 for (Map.Entry<String,TreeSet<String>> e: out.entrySet()){ System.out.println("== "+e.getKey()); for(String s:e.getValue()) System.out.println("   "+s);} } }
