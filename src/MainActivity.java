package ru.flashcheck.otg;
import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.io.*;
import java.nio.*;
import java.security.SecureRandom;
import java.util.concurrent.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.database.Cursor;
import android.provider.OpenableColumns;
import java.util.zip.ZipFile;

public class MainActivity extends Activity {
 static final String PERM="ru.flashcheck.otg.USB_PERMISSION";
 UsbManager usb; LinearLayout list; TextView status; Button refresh; boolean busy=false; Uri selectedZip=null,gameTree=null,extraNro=null; Button chooseZip,clearZip,chooseGame,chooseNro; TextView zipStatus, phase; ProgressBar bar; EditText targetName; long lastUi=0;
 final BroadcastReceiver receiver=new BroadcastReceiver(){
  public void onReceive(Context c,Intent i){
   if(PERM.equals(i.getAction())){
    UsbDevice d=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
    if(d!=null && usb.hasPermission(d)) confirm(d); else say("Разрешение USB не получено.");
   }
  }
 };
 public void onCreate(Bundle b){
  super.onCreate(b); usb=(UsbManager)getSystemService(USB_SERVICE);
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  LinearLayout page=new LinearLayout(this);page.setOrientation(1);page.setPadding(20,18,20,12); LinearLayout root=new LinearLayout(this);root.setOrientation(1); ScrollView body=new ScrollView(this);body.setFillViewport(true);body.addView(root);
  TextView title=new TextView(this); title.setText("FlashCheck OTG 0.5"); title.setTextSize(25);page.addView(title); phase=new TextView(this);phase.setText("Готов к работе");phase.setTextSize(15);page.addView(phase);bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);page.addView(bar,new LinearLayout.LayoutParams(-1,20));page.addView(body,new LinearLayout.LayoutParams(-1,0,1));
  TextView note=new TextView(this); note.setText("1. Выберите режим: диагностика или ZIP сборки.\n2. При необходимости добавьте папку игры и тестовый NRO.\n3. Подключите извлечённую в Android карту через OTG. Проверка и подготовка удаляют данные."); root.addView(note);
  chooseZip=new Button(this);chooseZip.setText("Выбрать ZIP сборки Switch");chooseZip.setOnClickListener(v->{if(!busy){Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,42);}});root.addView(chooseZip);
  clearZip=new Button(this);clearZip.setText("Только диагностика (без установки)");clearZip.setOnClickListener(v->{if(!busy){selectedZip=null;gameTree=null;extraNro=null;selection();}});root.addView(clearZip);
  chooseGame=new Button(this);chooseGame.setText("Папка игры (необязательно)");chooseGame.setOnClickListener(v->{if(!busy)new AlertDialog.Builder(this).setItems(new String[]{"Выбрать папку игры","Убрать игру и NRO"},(d,i)->{if(i==1){gameTree=null;extraNro=null;selection();}else startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),43);}).show();});root.addView(chooseGame);
  chooseNro=new Button(this);chooseNro.setText("Дополнительный NRO (необязательно)");chooseNro.setOnClickListener(v->{if(!busy)new AlertDialog.Builder(this).setItems(new String[]{"Выбрать NRO","Убрать дополнительный NRO"},(d,i)->{if(i==1){extraNro=null;selection();}else startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),44);}).show();});root.addView(chooseNro);
  targetName=new EditText(this);targetName.setSingleLine(true);targetName.setHint("Имя дополнительного NRO (авто, если пусто)");root.addView(targetName);zipStatus=new TextView(this);zipStatus.setText("Режим: диагностика. Для подготовки карты выберите ZIP.");root.addView(zipStatus);
  refresh=new Button(this); refresh.setText("Найти USB-накопители"); refresh.setOnClickListener(v->scan()); root.addView(refresh);
  list=new LinearLayout(this); list.setOrientation(1); root.addView(list);
  status=new TextView(this);status.setTextSize(14);status.setTextIsSelectable(true);root.addView(status);setContentView(page);
  IntentFilter f=new IntentFilter(PERM); if(Build.VERSION.SDK_INT>=33) registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED); else registerReceiver(receiver,f);
  scan();
 }
 @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
  if(result==RESULT_OK&&data!=null&&data.getData()!=null){if(request==42)selectedZip=data.getData();if(request==43)gameTree=data.getData();if(request==44)extraNro=data.getData();selection();}
 }
 String label(Uri u){if(u==null)return "—";try{if(DocumentsContract.isTreeUri(u))return doc(DocumentsContract.buildDocumentUriUsingTree(u,DocumentsContract.getTreeDocumentId(u))).name;try(Cursor c=getContentResolver().query(u,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(c!=null&&c.moveToFirst())return c.getString(0);}}catch(Exception ignored){}return u.getLastPathSegment();} void selection(){zipStatus.setText("Режим: "+(selectedZip==null?"диагностика":"подготовка Switch")+"\nZIP: "+label(selectedZip)+"\nИгра: "+label(gameTree)+"\nДоп. NRO: "+label(extraNro));}
 static void phoneOnly(Uri u,boolean tree)throws IOException{
  if(!"com.android.externalstorage.documents".equals(u.getAuthority()))throw new IOException("Выберите исходники из внутренней памяти телефона, не из USB.");
  String id=tree?DocumentsContract.getTreeDocumentId(u):DocumentsContract.getDocumentId(u);
  if(!id.startsWith("primary:"))throw new IOException("Исходники должны находиться во внутренней памяти телефона, не на USB.");
 }
 static class Doc{String id,name,mime;long size;Doc(String i,String n,String m,long s){id=i;name=n;mime=m;size=s;}}
 Doc doc(Uri u)throws IOException{
  try(Cursor c=getContentResolver().query(u,new String[]{"document_id","_display_name","mime_type","_size"},null,null,null)){
   if(c==null||!c.moveToFirst())throw new IOException("Документ не доступен");
   return new Doc(c.getString(0),c.getString(1),c.getString(2),c.isNull(3)?-1:c.getLong(3));
  }
 }
 InputStream openSource(Uri u)throws IOException{InputStream in=getContentResolver().openInputStream(u);if(in==null)throw new IOException("Исходник не открывается: "+u);return in;}
 void collect(Uri tree,String id,String prefix,List<Fat32.Extra> out,int depth)throws IOException{
  if(depth>32||out.size()>50000)throw new IOException("Слишком много файлов или уровней вложенности");
  Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
  try(Cursor c=getContentResolver().query(children,new String[]{"document_id","_display_name","mime_type","_size"},null,null,null)){
   if(c==null)throw new IOException("Не удалось прочитать папку "+prefix);
   while(c.moveToNext()){
    if(out.size()>=50000)throw new IOException("Слишком много файлов");
    String child=c.getString(0),name=c.getString(1),mime=c.getString(2);long size=c.isNull(3)?-1:c.getLong(3);
    if(name==null||name.indexOf('/')>=0||name.indexOf('\\')>=0)throw new IOException("Недопустимое имя файла");
    String path=prefix+"/"+name;Uri u=DocumentsContract.buildDocumentUriUsingTree(tree,child);
    if(DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)){out.add(new Fat32.Extra(path+"/",0,null));collect(tree,child,path,out,depth+1);}
    else{if(name.toLowerCase(Locale.ROOT).endsWith(".nro"))size=nroSize(u,size);if(size<0||size>0xffffffffL)throw new IOException("FAT32: неизвестный размер или файл >=4 ГиБ: "+path);out.add(new Fat32.Extra(path,size,()->openSource(u)));}
   }
  }
 }
 long nroSize(Uri u,long size)throws IOException{try(DataInputStream in=new DataInputStream(openSource(u))){byte[] h=new byte[32];in.readFully(h);if(h[16]!=78||h[17]!=82||h[18]!=79||h[19]!=48)throw new IOException("Нет NRO0: "+label(u));long declared=Integer.toUnsignedLong(ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN).getInt(24));if(size<=0){size=32;byte[] b=new byte[128*1024];int k;while((k=in.read(b))!=-1){size+=k;if(size>0xffffffffL)throw new IOException("NRO больше FAT32");}}if(declared<32||size<declared||size>0xffffffffL)throw new IOException("Неверный размер NRO: "+label(u));return size;}catch(EOFException e){throw new IOException("Пустой или неполный NRO: "+label(u));}}
 List<Fat32.Extra> sonicExtras(Uri tree,Uri nro,String wantedName)throws IOException{
  ArrayList<Fat32.Extra> out=new ArrayList<>();if(tree==null){if(nro!=null)throw new IOException("Сначала выберите папку игры");return out;}
  phoneOnly(tree,true);String id=DocumentsContract.getTreeDocumentId(tree);Doc d=doc(DocumentsContract.buildDocumentUriUsingTree(tree,id));
  if(d.name==null||d.name.isEmpty()||d.name.indexOf('/')>=0)throw new IOException("Недопустимая папка игры");
  String prefix="switch/"+d.name;out.add(new Fat32.Extra(prefix+"/",0,null));collect(tree,id,prefix,out,0);
  ArrayList<Fat32.Extra> originals=new ArrayList<>();for(Fat32.Extra e:out)if(e.source!=null&&e.path.startsWith(prefix+"/")&&e.path.substring(prefix.length()+1).indexOf('/')<0&&e.path.toLowerCase(Locale.ROOT).endsWith(".nro"))originals.add(e);
  if(originals.isEmpty())throw new IOException("В выбранной папке не найден NRO верхнего уровня");
  if(nro!=null){
   phoneOnly(nro,false);Doc extra=doc(nro);if(!extra.name.toLowerCase(Locale.ROOT).endsWith(".nro"))throw new IOException("Выберите корректный NRO");long extraSize=nroSize(nro,extra.size);
   Fat32.Extra primary=null;for(Fat32.Extra e:originals)if(e.path.equalsIgnoreCase(prefix+"/"+d.name+".nro"))primary=e;
   if(primary==null){if(originals.size()!=1)throw new IOException("Несколько NRO в папке: невозможно однозначно определить оригинал");primary=originals.get(0);}
   String base=primary.path.substring(0,primary.path.length()-4);int n=1;String target;while(true){target=base+n+".nro";boolean exists=false;for(Fat32.Extra e:out)if(e.path.equalsIgnoreCase(target)){exists=true;break;}if(!exists)break;n++;}
   if(!wantedName.isEmpty()){if(wantedName.indexOf('/')>=0||wantedName.indexOf(92)>=0)throw new IOException("Введите имя без пути");if(!wantedName.toLowerCase(Locale.ROOT).endsWith(".nro"))wantedName+=".nro";target=prefix+"/"+wantedName;for(Fat32.Extra e:out)if(e.path.equalsIgnoreCase(target))throw new IOException("Имя NRO уже занято: "+target);}out.add(new Fat32.Extra(target,extraSize,()->openSource(nro)));
  }
  return out;
 }
 void say(String s){runOnUiThread(()->status.setText(s));} void progress(String stage,long done,long total){int p=total<=0?0:(int)Math.min(100,done*100.0/total);long now=SystemClock.elapsedRealtime();if(p!=100&&now-lastUi<100)return;lastUi=now;runOnUiThread(()->{bar.setIndeterminate(false);bar.setProgress(p);phase.setText(stage+" — "+p+"%");});} void stage(String s){runOnUiThread(()->{bar.setIndeterminate(true);phase.setText(s);});}
 void scan(){if(busy)return; list.removeAllViews(); int n=0;
  for(UsbDevice d:usb.getDeviceList().values()){if(find(d)==null)continue; n++;
   Button b=new Button(this); b.setText(String.format(Locale.US,"USB %04x:%04x — %s",d.getVendorId(),d.getProductId(),d.getProductName())); b.setOnClickListener(v->{
    if(busy)return; if(usb.hasPermission(d))confirm(d); else {
     Intent i=new Intent(PERM).setPackage(getPackageName());
     usb.requestPermission(d,PendingIntent.getBroadcast(this,d.getDeviceId(),i,PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=31?PendingIntent.FLAG_MUTABLE:0)));
    }
   }); list.addView(b);
  } say(n==0?"Подключите USB-картридер через OTG. Поддерживается USB Mass Storage BOT.":"Выберите нужный внешний накопитель.");
 }
 static UsbInterface find(UsbDevice d){for(int i=0;i<d.getInterfaceCount();i++){UsbInterface x=d.getInterface(i);if(x.getInterfaceClass()==8&&x.getInterfaceSubclass()==6&&x.getInterfaceProtocol()==80)return x;}return null;}
 void confirm(UsbDevice d){if(busy)return;if(selectedZip==null&&(gameTree!=null||extraNro!=null)){say("Для подготовки карты с игрой сначала выберите ZIP сборки Switch.");return;} new AlertDialog.Builder(this).setTitle("УДАЛЕНИЕ ДАННЫХ")
  .setMessage("Тест перезапишет блоки выбранного внешнего USB-устройства. Все файлы и разделы могут быть уничтожены. Если выбран ZIP, после диагностики будет предложена новая разметка. Убедитесь, что ZIP находится в памяти телефона, USB-накопитель извлечён программно, резервная копия сделана.")
  .setNegativeButton("Отмена",null).setPositiveButton("Уничтожить данные и проверить",(a,b)->start(d)).show();}
 void start(UsbDevice d){if(busy)return; busy=true; refresh.setEnabled(false); for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).setEnabled(false);
  final Uri zip=selectedZip, game=gameTree, nro=extraNro;final String wantedName=targetName.getText().toString().trim();targetName.setEnabled(false);stage("Проверка исходников");chooseZip.setEnabled(false);clearZip.setEnabled(false);chooseGame.setEnabled(false);chooseNro.setEnabled(false);
  new Thread(()->{File copy=null;try{
   List<Fat32.Extra> extras=sonicExtras(game,nro,wantedName);
   if(zip!=null){phoneOnly(zip,false);say("Проверка ZIP во внутренней памяти телефона…");long zipSize=doc(zip).size;copy=File.createTempFile("switch-pack-", ".zip",getCacheDir());
    try(InputStream in=getContentResolver().openInputStream(zip);OutputStream out=new FileOutputStream(copy)){
     if(in==null)throw new IOException("ZIP не открывается");byte[] b=new byte[128*1024];long n=0;int k;while((k=in.read(b))!=-1){n+=k;if(n>1024L*1024*1024)throw new IOException("ZIP больше 1 ГиБ");out.write(b,0,k);if(zipSize>0)progress("Чтение ZIP",n,zipSize);}
    }
    stage("Проверка CRC архива");try(ZipFile z=new ZipFile(copy)){Fat32.validate(z);Fat32.tree(z,extras);}
   }
   try(Bot bot=new Bot(usb,d)){
    Probe p=runProbe(bot);
    if(zip!=null){
     if(p.sector!=512)throw new IOException("Подготовка поддерживает только 512-байтовые сектора");
     if(p.safe<4L*1024*1024*1024)throw new IOException("Безопасный размер не установлен или меньше 4 ГиБ. Разметка отменена.");
     long usable=p.safe/512;int raw;try(ZipFile z=new ZipFile(copy)){raw=askPlan(p,z,extras);if(raw>=0)Fat32.checkFit(usable,raw,z,extras);}
     if(raw<0){say(p.report+"\nПодготовка отменена.");return;}stage("Разметка и запись");
     try(ZipFile z=new ZipFile(copy)){
      Fat32.prepare(new Fat32.Disk(){
       public void write(long lba,byte[] b)throws IOException{bot.rw(lba,b.length/512,b,false);}
       public byte[] read(long lba,int sectors)throws IOException{return bot.rw(lba,sectors,new byte[sectors*512],true);}
      },usable,raw,z,extras, new Fat32.Status(){public void say(String msg){MainActivity.this.say(p.report+"\n\n"+msg);}public void progress(String stage,long done,long total){MainActivity.this.progress(stage,done,total);}},()->flush(bot));
     }
     say(p.report+"\n\nКарта подготовлена. FAT32 и файлы проверены чтением.\n"+(raw==0?"RAW не выделен. В Hekate выбирайте sysMMC, если согласны работать с внутренней системой.":"RAW зарезервирован: "+raw+" ГиБ. В Hekate: emuMMC → Create emuMMC → SD Partition → Part 1. Не форматируйте карту заново.")+"\nБезопасно отключите OTG. Полная проверка физической памяти не выполнялась.");
    }
   }
  progress("Готово",1,1);
  }catch(Exception e){stage("Операция прервана");say("Операция прервана: "+e.getMessage()+"\nНе считайте карту готовой. Записанные блоки могли повредить данные.");}
  finally{if(copy!=null)copy.delete();runOnUiThread(()->{busy=false;bar.setIndeterminate(false);targetName.setEnabled(true);chooseZip.setEnabled(true);clearZip.setEnabled(true);chooseGame.setEnabled(true);chooseNro.setEnabled(true);refresh.setEnabled(true);for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).setEnabled(true);});}}).start();
 }
 static byte[] pattern(long seed,long lba,int bytes){byte[] b=new byte[bytes];new Random(seed^Long.rotateLeft(lba*0x9E3779B97F4A7C15L,23)).nextBytes(b);ByteBuffer.wrap(b).putLong(lba).putLong(seed);return b;}
 static String gb(long b){return String.format(Locale.US,"%.2f ГБ / %.2f ГиБ",b/1e9,b/1073741824.0);}
 static long gcd(long a,long b){while(b!=0){long t=a%b;a=b;b=t;}return Math.abs(a);}
 String flush(Bot bot)throws IOException{
  try{bot.cmd(new byte[]{0x35,0,0,0,0,0,0,0,0,0},new byte[0],false);return "Сброс кэша: OK.";}
  catch(ScsiFailure e){
   String sense;
   try{byte[] b=bot.cmd(new byte[]{3,0,0,0,18,0},new byte[18],true);
    int response=b[0]&127;int key=(response==0x72||response==0x73)?b[1]&15:b[2]&15;
    int asc=(response==0x72||response==0x73)?b[2]&255:b[12]&255;
    int ascq=(response==0x72||response==0x73)?b[3]&255:b[13]&255;
    sense=String.format(Locale.US,"sense %02x/%02x/%02x",key,asc,ascq);
   }catch(ScsiFailure se){sense="REQUEST SENSE отклонён";}
   return "Сброс кэша 0x35 отклонён ("+sense+"). Проверка чтения продолжена; сохранность после отключения питания не подтверждена.";
  }
 }
 static class Probe{long safe;int sector;boolean bad;String report;Probe(long a,int b,boolean c,String d){safe=a;sector=b;bad=c;report=d;}}
 int askPlan(Probe p,ZipFile z,List<Fat32.Extra> extras)throws Exception{
  final CountDownLatch latch=new CountDownLatch(1);final int[] result={-1};
  ArrayList<Integer> sizes=new ArrayList<>();ArrayList<String> labels=new ArrayList<>();long usable=p.safe/512;
  int preferred=p.safe<24*Fat32.G?5:p.safe<48*Fat32.G?8:p.safe<192*Fat32.G?12:30;
  for(int raw:new int[]{5,6,8,10,12,16,24,30,0})try{long free=Fat32.freeBytes(usable,raw,z,extras);sizes.add(raw);labels.add((raw==0?"Только FAT32 / sysMMC":raw+" ГиБ emuMMC")+(raw==preferred?" (рекомендуемый)":"")+" — свободно после записи "+gb(free));}catch(IOException ignored){}
  if(sizes.isEmpty())throw new IOException("Ни одна разметка не вмещает выбранные файлы");
  runOnUiThread(()->{bar.setIndeterminate(false);phase.setText("Выберите разметку");new AlertDialog.Builder(this).setTitle("Проверенный предел: "+gb(p.safe)).setItems(labels.toArray(new String[0]),(d,w)->{int raw=sizes.get(w);new AlertDialog.Builder(this).setTitle(raw==0?"Использовать sysMMC?":"Создать RAW "+raw+" ГиБ?").setMessage(labels.get(w)+"\n"+(raw==0?"Система и ярлыки будут общими для карт.":"В Hekate затем создайте emuMMC на готовом разделе.")).setPositiveButton("Записать",(x,y)->{result[0]=raw;latch.countDown();}).setNegativeButton("Отмена",(x,y)->latch.countDown()).setOnCancelListener(x->latch.countDown()).show();}).setNegativeButton("Отмена",(d,w)->latch.countDown()).setOnCancelListener(d->latch.countDown()).show();});
  if(!latch.await(10,TimeUnit.MINUTES))return -1;return result[0];
 }
 Probe runProbe(Bot bot)throws Exception{
  byte[] cap=bot.cmd(new byte[]{0x25,0,0,0,0,0,0,0,0,0},new byte[8],true);
  ByteBuffer bb=ByteBuffer.wrap(cap).order(ByteOrder.BIG_ENDIAN); long last=Integer.toUnsignedLong(bb.getInt());int sector=bb.getInt();
  if(last==0xffffffffL||sector<512||sector>4096||(sector&(sector-1))!=0)throw new IOException("Неподдерживаемая геометрия READ CAPACITY(10)");
  long count=last+1, size=count*sector; int blocks=4096/sector; long end=count-blocks;
  if(end<blocks*4L)throw new IOException("Накопитель слишком мал");
  long stride=Math.max((64L*1024*1024)/sector,((count/4096+blocks-1)/blocks)*blocks);
  TreeSet<Long> points=new TreeSet<>(); for(long p=0;p<=end;p+=stride)points.add(p);
  points.add(end-(end%blocks)); points.add((long)blocks);
  for(long bytes=1L<<30;bytes<size;bytes*=2){long p=(bytes/sector/blocks)*blocks;if(p<=end)points.add(p);if(p>=blocks)points.add(p-blocks);if(bytes>Long.MAX_VALUE/2)break;}
  for(int n:new int[]{8,16,24,32,48,64,96,128,256,512}){long p=((n*1000000000L)/sector/blocks)*blocks;if(p<=end)points.add(p);if(p>=blocks&&p-blocks<=end)points.add(p-blocks);}
  // Probe common real flash capacities, including decimal and binary boundaries.
  for(int n:new int[]{8,16,24,32,40,48,56,60,64,96,128,256,512}){
   for(long center:new long[]{n*1000000000L,n*1073741824L}){
    for(int delta=-16;delta<=16;delta++){
     long addr=center+delta*1048576L;
     if(addr>=0){long p=(addr/sector/blocks)*blocks;if(p<=end)points.add(p);}
    }
   }
  }
  long seed=new SecureRandom().nextLong();int i=0; say("Заявлено: "+gb(size)+"\nКонтрольных блоков: "+points.size()+"\nЗапись…");
  for(long p:points.descendingSet()){bot.rw(p,blocks,pattern(seed,p,blocks*sector),false);++i;progress("Диагностика • запись",i,points.size());if(i%64==0)say("Заявлено: "+gb(size)+"\nЗапись: "+i+" / "+points.size());}
  String flushResult=flush(bot);
  int bad=0,good=0,aliases=0,goodAfterBad=0;long firstBad=-1,lastGoodBefore=-1,period=0;StringBuilder detail=new StringBuilder();i=0;
  for(long p:points){
   byte[] got=bot.rw(p,blocks,new byte[blocks*sector],true);
   if(Arrays.equals(got,pattern(seed,p,blocks*sector))){good++;if(firstBad<0)lastGoodBefore=p;else goodAfterBad++;}
   else{
    bad++;if(firstBad<0)firstBad=p;
    ByteBuffer h=ByteBuffer.wrap(got);long other=h.getLong(),cookie=h.getLong();
    boolean alias=cookie==seed&&other!=p&&points.contains(other)&&Arrays.equals(got,pattern(seed,other,blocks*sector));
    if(alias){aliases++;period=gcd(period,Math.abs(p-other));}
    if(bad<=12)detail.append("\n").append(gb(p*sector)).append(alias?" → данные адреса "+gb(other*sector):" → повреждение/пустой блок");
   }
   ++i;progress("Диагностика • чтение",i,points.size());if(i%64==0)say("Проверка: "+i+" / "+points.size()+"\nОшибок данных: "+bad);
  }
  String s="Заявлено: "+gb(size)+"\nКонтрольных блоков: "+points.size()+"\nСовпало: "+good+"\nНе совпало: "+bad+"\n"+flushResult;
  if(bad>0){
   s+="\n\nОБНАРУЖЕНО ПОВРЕЖДЕНИЕ ИЛИ ПОДДЕЛЬНАЯ ЁМКОСТЬ.";
   if(aliases>0)s+="\nПеренаправленные адреса: "+aliases+"\nПредполагаемый период зеркалирования: "+gb(period*sector)+" (не гарантированная ёмкость).";
   if(lastGoodBefore>=0&&goodAfterBad==0)s+="\nГраница корректных проб: "+gb(lastGoodBefore*sector)+" — "+gb(firstBad*sector)+".";
   else s+="\nПервый несовпавший адрес: "+gb(firstBad*sector)+".";
   s+=detail;
  }else s+="\nВыборочная проверка пройдена. Подлинность всей ёмкости НЕ доказана: требуется полный тест.";
  long safe=0; if(bad==0)safe=(size-16L*1024*1024)/(1024*1024)*(1024*1024); else if(lastGoodBefore>0&&goodAfterBad==0)safe=(lastGoodBefore*sector/1073741824L)*1073741824L;
  if(safe>0)s+="\nПредлагаемый предел разделов: "+gb(safe)+" (по выборочной проверке).";
  say(s+"\n\nТестовые записи не восстановлены. Переподключите и отформатируйте карту перед использованием.");return new Probe(safe,sector,bad>0,s);
 }
 static class ScsiFailure extends IOException{
  ScsiFailure(int op,int res){super("SCSI 0x"+Integer.toHexString(op)+" status 1 residue "+res);}
 }
 static class Bot implements AutoCloseable{
  UsbDeviceConnection conn;UsbInterface iface;UsbEndpoint in,out;int tag=1;
  Bot(UsbManager m,UsbDevice d)throws IOException{
   iface=find(d);if(iface==null)throw new IOException("Нет USB Mass Storage BOT");
   for(int i=0;i<iface.getEndpointCount();i++){UsbEndpoint e=iface.getEndpoint(i);if(e.getType()==2){if(e.getDirection()==128)in=e;else out=e;}}
   if(in==null||out==null)throw new IOException("Нет bulk endpoints");
   conn=m.openDevice(d);if(conn==null)throw new IOException("Не удалось открыть USB");
   try{if(!conn.claimInterface(iface,true))throw new IOException("USB занят");
    byte[] lun=new byte[1];int n=conn.controlTransfer(0xa1,0xfe,0,iface.getId(),lun,1,2000);
    if(n==1&&lun[0]!=0)throw new IOException("Несколько LUN: используйте односекционный картридер");
   }catch(IOException|RuntimeException e){close();throw e;}
  }
  void send(UsbEndpoint e,byte[] b)throws IOException{int offset=0;while(offset<b.length){int len=Math.min(16384,b.length-offset);int n=conn.bulkTransfer(e,b,offset,len,10000);if(n<=0)throw new IOException("USB transfer failed ("+offset+"/"+b.length+")");offset+=n;}}
  byte[] cmd(byte[] cdb,byte[] data,boolean read)throws IOException{
   int t=tag++;ByteBuffer h=ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN);h.putInt(0x43425355).putInt(t).putInt(data.length).put((byte)(read?128:0)).put((byte)0).put((byte)cdb.length).put(cdb);
   send(out,h.array());if(data.length>0)send(read?in:out,data);
   byte[] csw=new byte[13];send(in,csw);ByteBuffer b=ByteBuffer.wrap(csw).order(ByteOrder.LITTLE_ENDIAN);
   int sig=b.getInt(),rt=b.getInt(),res=b.getInt(),st=b.get()&255;
   if(sig!=0x53425355||rt!=t)throw new IOException("Неверный USB BOT CSW");
   if(st==1)throw new ScsiFailure(cdb[0]&255,res);
   if(res!=0||st!=0)throw new IOException("SCSI 0x"+Integer.toHexString(cdb[0]&255)+" status "+st+" residue "+res);
   return data;
  }
  byte[] rw(long p,int n,byte[] b,boolean read)throws IOException{
   ByteBuffer c=ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN);c.put((byte)(read?0x28:0x2a)).put((byte)0).putInt((int)p).put((byte)0).putShort((short)n).put((byte)0);return cmd(c.array(),b,read);
  }
  public void close(){if(conn!=null){try{conn.releaseInterface(iface);}finally{conn.close();}}}
 }
 @Override public void onDestroy(){unregisterReceiver(receiver);super.onDestroy();}
}