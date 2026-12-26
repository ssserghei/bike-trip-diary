import java.util.*;import java.nio.file.*;import md.serghei.tripdiary.*;
public class Read{public static void main(String[] a)throws Exception{var o=new StringBuilder();
for(String l:Files.readAllLines(Path.of("/tmp/in.txt"))){String[] p=l.split("\u0001",3);var m=new HashMap<String,String>();
for(String t:p[2].split("\u0002")){int e=t.indexOf('=');if(e>0)m.put(t.substring(0,e),t.substring(e+1));}
Found f=SearchText.INSTANCE.read(m,Double.parseDouble(p[0]),Double.parseDouble(p[1]));if(f==null)continue;
o.append(String.join("\t",f.getKind().name(),f.getSub(),f.getName(),f.getRu(),f.getKeys(),""+f.getLat(),""+f.getLon(),f.getArea(),""+f.getRank()).replace("\n"," ")).append("\n");}
Files.writeString(Path.of("/tmp/out.tsv"),o);}}
