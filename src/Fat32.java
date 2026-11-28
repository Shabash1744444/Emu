package ru.flashcheck.otg;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

public final class Fat32 {
 public interface Disk {void write(long lba,byte[] b)throws IOException;byte[] read(long lba,int sectors)throws IOException;}
 public interface Status{void say(String s);default void progress(String stage,long done,long total){}}
 public interface Flush{String flush()throws IOException;}
 public interface Source{InputStream open()throws IOException;}
 public static class Extra{final String path;final long size;final Source source;public Extra(String p,long s,Source x){path=p;size=s;source=x;}}
 static final long G=1073741824L;static final int SECTOR=512, CHUNK=128*1024;
 static final int EOC=0x0FFFFFFF;
 static long ceil(long a,long b){return (a+b-1)/b;}
 static byte[] ascii(String s){return s.getBytes(StandardCharsets.US_ASCII);}
 static void u16(byte[] b,int at,int v){b[at]=(byte)v;b[at+1]=(byte)(v>>>8);}
 static void u32(byte[] b,int at,long v){u16(b,at,(int)v);u16(b,at+2,(int)(v>>>16));}
 static void sig(byte[] b){b[510]=0x55;b[511]=(byte)0xAA;}
 static byte[] digest(byte[] b)throws IOException{try{return MessageDigest.getInstance("SHA-256").digest(b);}catch(NoSuchAlgorithmException e){throw new IOException(e);}}
 public static int autoRawGiB(long sectors,boolean suspect){long bytes=sectors*512;if(suspect||bytes<24*G)return 0;if(bytes<48*G)return 8;if(bytes<192*G)return 12;return 30;}
 static class Node{
  String name;boolean dir;ZipEntry zip;Source source;byte[] generated;long size;int first,clusters;byte[] shortName;Node parent;
  TreeMap<String,Node> children=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
  Node(String n,boolean d,Node p){name=n;dir=d;parent=p;}
 }
 static Node tree(ZipFile z)throws IOException{return tree(z,Collections.emptyList());}
 static Node tree(ZipFile z,List<Extra> extras)throws IOException{
  Node root=new Node("",true,null);long total=0;int entries=0;
  Enumeration<? extends ZipEntry> it=z.entries();while(it.hasMoreElements()){
   ZipEntry e=it.nextElement();String name=e.getName();boolean dir=e.isDirectory();if(++entries>12000)throw new IOException("Слишком много файлов");
   if(name.startsWith("/")||name.indexOf('\\')>=0)throw new IOException("Недопустимый путь ZIP");
   if(dir)name=name.substring(0,name.length()-1);String[] parts=name.split("/",-1);Node p=root;
   for(int i=0;i<parts.length;i++){
    String part=parts[i];if(part.isEmpty()||part.equals(".")||part.equals("..")||part.length()>255||part.endsWith(".")||part.endsWith(" "))throw new IOException("Недопустимое имя: "+part);
    for(char c:part.toCharArray())if(c<32||"\":*?<>|".indexOf(c)>=0)throw new IOException("Недопустимое имя: "+part);
    boolean d=i<parts.length-1||dir;Node n=p.children.get(part);
    if(n==null){n=new Node(part,d,p);p.children.put(part,n);}else if(n.dir!=d||!d||!n.name.equals(part))throw new IOException("Конфликт имён ZIP: "+name);
    if(!d){n.zip=e;n.size=e.getSize();if(n.size<0||n.size>0xFFFFFFFFL)throw new IOException("Размер файла не поддерживается FAT32");total+=n.size;if(total>2*G)throw new IOException("Распакованный ZIP больше 2 ГиБ");}
    p=n;
   }
  }
  for(Extra e:extras){
   if(++entries>62000)throw new IOException("Слишком много файлов");
   boolean dir=e.source==null;String path=e.path;
   if(dir&&path.endsWith("/"))path=path.substring(0,path.length()-1);
   String[] parts=path.split("/",-1);Node p=root;
   for(int i=0;i<parts.length;i++){
    String part=parts[i];if(part.isEmpty()||part.equals(".")||part.equals("..")||part.length()>255||part.endsWith(".")||part.endsWith(" "))throw new IOException("Недопустимое имя: "+part);
    for(char c:part.toCharArray())if(c<32||"\\\":*?<>|".indexOf(c)>=0||c==92)throw new IOException("Недопустимое имя: "+part);
    boolean d=i<parts.length-1||dir;Node n=p.children.get(part);
    if(n==null){n=new Node(part,d,p);p.children.put(part,n);}else if(n.dir!=d||!d||!n.name.equals(part))throw new IOException("Конфликт имён: "+path);
    if(!d){n.size=e.size;n.source=e.source;if(n.size<0||n.size>0xffffffffL)throw new IOException("FAT32: файл больше 4 ГиБ");}
    p=n;
   }
  }
  for(String p:new String[]{"atmosphere/package3","bootloader/hekate_ipl.ini","bootloader/sys/nyx.bin"}){
   Node n=root;for(String c:p.split("/")){n=n.children.get(c);if(n==null)throw new IOException("Не найдена обязательная часть сборки: "+p);}
   if(n.dir||n.size==0)throw new IOException("Пустой файл: "+p);
  }
  return root;
 }
 public static void validate(ZipFile z)throws IOException{
  tree(z);byte[] b=new byte[65536];Enumeration<? extends ZipEntry> en=z.entries();
  while(en.hasMoreElements()){ZipEntry e=en.nextElement();if(e.isDirectory())continue;CRC32 crc=new CRC32();long n=0;try(InputStream in=z.getInputStream(e)){int k;while((k=in.read(b))!=-1){crc.update(b,0,k);n+=k;}}
   if(n!=e.getSize()||crc.getValue()!=e.getCrc())throw new IOException("ZIP CRC: "+e.getName());}
 }
 static void generated(Node root,String name,String text)throws IOException{if(root.children.containsKey(name))throw new IOException("ZIP already contains "+name);Node n=new Node(name,false,root);n.generated=text.getBytes(StandardCharsets.UTF_8);n.size=n.generated.length;root.children.put(name,n);}
 static int slots(String s){return (s.length()+1+12)/13;}
 static String clean(String s){StringBuilder b=new StringBuilder();for(char c:s.toUpperCase(Locale.ROOT).toCharArray())if((c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='_')b.append(c);return b.length()==0?"FILE":b.toString();}
 static void names(Node d){int i=0;for(Node n:d.children.values()){
  String base=n.name,ext="";int dot=base.lastIndexOf('.');if(dot>0&&!n.dir){ext=clean(base.substring(dot+1));base=base.substring(0,dot);}base=clean(base);
  String suffix="~"+(++i);base=base.substring(0,Math.min(base.length(),8-suffix.length()))+suffix;ext=ext.substring(0,Math.min(3,ext.length()));
  n.shortName=ascii(String.format(Locale.US,"%-8s%-3s",base,ext));if(n.dir)names(n);
 }}
 static class Layout{
  final long start=32768, sectors,rawStart,rawSize;final int spc,cb,fatS,clusters;int next=2;final long data;
  Layout(long usable,int raw)throws IOException{
   long end=usable-2048;long rawN=raw*G/512;
   rawStart=raw==0?0:((end-rawN)/2048)*2048;rawSize=raw==0?0:rawN;
   sectors=(raw==0?end:rawStart)-start;
   if(sectors<4L*1024*1024||sectors>0xffffffffL||rawStart<0)throw new IOException("Недостаточно места или MBR >2 ТиБ");
   spc=sectors<8L*1024*1024?32:64;cb=spc*512;
   long f=ceil((sectors/spc+2)*4,512);while(true){long c=(sectors-32-2*f)/spc;long need=ceil((c+2)*4,512);if(need<=f)break;f=need;}
   fatS=(int)f;clusters=(int)((sectors-32-2*f)/spc);if(clusters<65525||clusters>=0x0ffffff5)throw new IOException("Некорректное число кластеров FAT32");
   data=start+32+2*f;
  }
  void alloc(Node n)throws IOException{long bytes=n.size;if(n.dir){long entries=n.parent==null?1:2;for(Node child:n.children.values())entries+=1+slots(child.name);bytes=(entries+1)*32;}
   n.clusters=(int)ceil(bytes,cb);if(n.clusters>0){n.first=next;next+=n.clusters;if(next>clusters+2)throw new IOException("ZIP не помещается на FAT32");}
   if(n.dir)for(Node child:n.children.values())alloc(child);
  }
  long lba(int c){return data+(long)(c-2)*spc;}
 }
 static class Record {long lba;int count;byte[] hash;Record(long l,byte[] b)throws IOException{lba=l;count=b.length/512;hash=digest(b);}}
 static class Verified{
  Disk disk;ArrayList<Record> records=new ArrayList<>();Status status;long written,total;Verified(Disk d,Status s,long t){disk=d;status=s;total=t;}
  void write(long l,byte[] b)throws IOException{if(b.length==0||b.length%512!=0||b.length>CHUNK)throw new IOException("Invalid write length");disk.write(l,b);records.add(new Record(l,b));written+=b.length;status.progress("Запись файлов и FAT32",written,total);}
  void verify(Status status)throws IOException{long done=0;for(Record r:records){if(!Arrays.equals(digest(disk.read(r.lba,r.count)),r.hash))throw new IOException("Ошибка контрольного чтения LBA "+r.lba);done+=(long)r.count*512;status.progress("Контрольное чтение SHA-256",done,written);}}
 }
 static byte[] boot(Layout l){byte[] b=new byte[512];b[0]=(byte)0xEB;b[1]=0x58;b[2]=(byte)0x90;System.arraycopy(ascii("MSWIN4.1"),0,b,3,8);u16(b,11,512);b[13]=(byte)l.spc;u16(b,14,32);b[16]=2;b[21]=(byte)0xF8;u16(b,24,63);u16(b,26,255);u32(b,28,l.start);u32(b,32,l.sectors);u32(b,36,l.fatS);u32(b,44,2);u16(b,48,1);u16(b,50,6);b[64]=(byte)0x80;b[66]=0x29;u32(b,67,new Random().nextInt());System.arraycopy(ascii("SWITCH SD  "),0,b,71,11);System.arraycopy(ascii("FAT32   "),0,b,82,8);sig(b);return b;}
 static byte[] fsinfo(Layout l){byte[] b=new byte[512];u32(b,0,0x41615252);u32(b,484,0x61417272);u32(b,488,l.clusters-(l.next-2));u32(b,492,l.next);u32(b,508,0xAA550000L);return b;}
 static void part(byte[] b,int at,int type,long start,long size){b[at+1]=(byte)0xFE;b[at+2]=(byte)0xFF;b[at+3]=(byte)0xFF;b[at+4]=(byte)type;b[at+5]=(byte)0xFE;b[at+6]=(byte)0xFF;b[at+7]=(byte)0xFF;u32(b,at+8,start);u32(b,at+12,size);}
 static byte[] mbr(Layout l){byte[] b=new byte[512];u32(b,440,new Random().nextInt());part(b,446,0x0C,l.start,l.sectors);if(l.rawSize>0)part(b,462,0xE0,l.rawStart,l.rawSize);sig(b);return b;}
 static byte[] entry(byte[] name,int attr,int cl,long size){byte[] b=new byte[32];System.arraycopy(name,0,b,0,11);b[11]=(byte)attr;u16(b,16,0x5D61);u16(b,18,0x5D61);u16(b,20,cl>>>16);u16(b,24,0x5D61);u16(b,26,cl);u32(b,28,size);return b;}
 static int checksum(byte[] name){int n=0;for(byte b:name)n=(((n&1)<<7)+(n>>>1)+(b&255))&255;return n;}
 static void lfn(ByteArrayOutputStream out,Node n)throws IOException{
  int count=slots(n.name),sum=checksum(n.shortName);int[] pos={1,3,5,7,9,14,16,18,20,22,24,28,30};
  for(int j=count;j>=1;j--){byte[] b=new byte[32];b[0]=(byte)(j|(j==count?0x40:0));b[11]=0x0f;b[13]=(byte)sum;
   for(int k=0;k<13;k++){int i=(j-1)*13+k;u16(b,pos[k],i<n.name.length()?n.name.charAt(i):i==n.name.length()?0:0xffff);}out.write(b);}
  out.write(entry(n.shortName,n.dir?0x10:0x20,n.first,n.dir?0:n.size));
 }
 static void directory(Node n,Layout l,Verified v)throws IOException{
  ByteArrayOutputStream o=new ByteArrayOutputStream();
  if(n.parent==null)o.write(entry(ascii("SWITCH SD  "),8,0,0));else{o.write(entry(ascii(".          "),16,n.first,0));o.write(entry(ascii("..         "),16,n.parent.parent==null?0:n.parent.first,0));}
  for(Node c:n.children.values())lfn(o,c);
  byte[] all=Arrays.copyOf(o.toByteArray(),n.clusters*l.cb);
  for(int off=0;off<all.length;off+=CHUNK){int count=Math.min(CHUNK,all.length-off);v.write(l.lba(n.first)+off/512,Arrays.copyOfRange(all,off,off+count));}
 }
 static void data(Node n,Layout l,Verified v,ZipFile z,Status status)throws IOException{
  if(n.dir){directory(n,l,v);for(Node c:n.children.values())data(c,l,v,z,status);return;}
  if(n.clusters==0){if(n.source!=null)try(InputStream in=n.source.open()){if(in.read()!=-1)throw new IOException("Неверный нулевой размер "+n.name);}return;}
  status.say("Запись: "+n.name);
  CRC32 crc=new CRC32();long left=n.size,allocated=(long)n.clusters*l.cb,off=0;
  try(InputStream in=n.generated!=null?new ByteArrayInputStream(n.generated):(n.source!=null?n.source.open():z.getInputStream(n.zip))){
   while(allocated>0){int k=(int)Math.min(CHUNK,allocated);byte[] b=new byte[k];int wanted=(int)Math.min(left,k),done=0;while(done<wanted){int got=in.read(b,done,wanted-done);if(got<0)throw new IOException("Неполный файл "+n.name);done+=got;}crc.update(b,0,wanted);left-=wanted;v.write(l.lba(n.first)+off/512,b);off+=k;allocated-=k;}
   if(left!=0||in.read()!=-1)throw new IOException("Размер файла "+n.name);
  }
  if(n.zip!=null&&crc.getValue()!=n.zip.getCrc())throw new IOException("CRC файла "+n.name);
 }
 static void chain(Node n,int[] table){if(n.clusters>0)for(int j=0;j<n.clusters;j++)table[n.first+j]=j==n.clusters-1?EOC:n.first+j+1;for(Node c:n.children.values())chain(c,table);}
 public static long freeBytes(long usable,int raw,ZipFile z,List<Extra> extras)throws IOException{Node root=tree(z,extras);Layout l=new Layout(usable,raw);generated(root,"FLASHCHECK_SETUP.txt","Prepared by FlashCheck");l.alloc(root);return (long)(l.clusters-(l.next-2))*l.cb;} public static void checkFit(long usable,int raw,ZipFile z,List<Extra> extras)throws IOException{freeBytes(usable,raw,z,extras);}
 public static void prepare(Disk disk,long usable,int raw,ZipFile z,Status status,Flush flush)throws IOException{prepare(disk,usable,raw,z,Collections.emptyList(),status,flush);}
 public static void prepare(Disk disk,long usable,int raw,ZipFile z,List<Extra> extras,Status status,Flush flush)throws IOException{
  Node root=tree(z,extras);Layout l=new Layout(usable,raw);
  generated(root,"FLASHCHECK_SETUP.txt",raw==0?"Prepared by FlashCheck. No RAW partition. Do not follow ZIP repartition instructions. Use sysMMC only if intended.":"Prepared by FlashCheck. RAW partition is empty. Do not repartition. In Hekate create emuMMC > SD Partition > Part 1.");
  names(root);l.alloc(root);Verified v=new Verified(disk,status,(long)(l.next-2)*l.cb+32*512+2L*l.fatS*512+(l.rawSize>0?CHUNK:0));
  // Invalidate old MBR/GPT before writing; publish new MBR only after checks.
  status.say("Создание FAT32: "+(l.sectors*512/G)+" ГиБ; RAW: "+raw+" ГиБ");
  disk.write(0,new byte[CHUNK]);disk.write(usable-256,new byte[CHUNK]);
  if(l.rawSize>0)v.write(l.rawStart,new byte[CHUNK]);
  byte[] reserved=new byte[32*512],boot=boot(l),fs=fsinfo(l);System.arraycopy(boot,0,reserved,0,512);System.arraycopy(fs,0,reserved,512,512);System.arraycopy(boot,0,reserved,6*512,512);System.arraycopy(fs,0,reserved,7*512,512);v.write(l.start,reserved);
  int[] fat=new int[l.next];fat[0]=0x0ffffff8;fat[1]=EOC;chain(root,fat);
  for(int copy=0;copy<2;copy++){status.say("Таблица FAT32 "+(copy+1)+"/2");long bytes=(long)l.fatS*512;
   for(long off=0;off<bytes;off+=CHUNK){int len=(int)Math.min(CHUNK,bytes-off);byte[] b=new byte[len];for(int pos=0;pos<len;pos+=4){long idx=(off+pos)/4;if(idx>=fat.length)break;u32(b,pos,fat[(int)idx]);}v.write(l.start+32+(long)copy*l.fatS+off/512,b);}
  }
  data(root,l,v,z,status);status.say(flush.flush());v.verify(status);
  byte[] m=mbr(l);disk.write(0,m);status.say(flush.flush());if(!Arrays.equals(disk.read(0,1),m))throw new IOException("MBR verification failed");
 }
 public static void main(String[] args)throws Exception{
  long usable=Long.parseLong(args[2])*G/512;
  try(RandomAccessFile f=new RandomAccessFile(args[0],"rw");ZipFile z=new ZipFile(args[1])){
   f.setLength(usable*512);validate(z);List<Extra> extras=new ArrayList<>();if(args.length>4){File original=new File(args[4]);File patch=new File(args[5]);extras.add(new Extra("switch/MarathonRecomp/MarathonRecomp.nro",original.length(),()->new FileInputStream(original)));extras.add(new Extra("switch/MarathonRecomp/MarathonRecomp1.nro",patch.length(),()->new FileInputStream(patch)));extras.add(new Extra("switch/MarathonRecomp/assets/test.bin",original.length(),()->new FileInputStream(original)));}prepare(new Disk(){public void write(long l,byte[] b)throws IOException{f.seek(l*512);f.write(b);}public byte[] read(long l,int n)throws IOException{byte[] b=new byte[n*512];f.seek(l*512);f.readFully(b);return b;}},usable,Integer.parseInt(args[3]),z,extras,System.out::println,()->{f.getFD().sync();return "flush OK";});
  }
 }
}