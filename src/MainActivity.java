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

public class MainActivity extends Activity {
 static final String PERM="ru.flashcheck.otg.USB_PERMISSION";
 UsbManager usb; LinearLayout list; TextView status; Button refresh; boolean busy=false;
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
  LinearLayout root=new LinearLayout(this); root.setOrientation(1); root.setPadding(24,24,24,24);
  TextView title=new TextView(this); title.setText("FlashCheck OTG 0.1"); title.setTextSize(25); root.addView(title);
  TextView note=new TextView(this); note.setText("Быстрая выборочная проверка microSD и USB-флешек. Перед тестом сохраните данные и извлеките накопитель через настройки Android, не отключая OTG. Тест разрушительный."); root.addView(note);
  refresh=new Button(this); refresh.setText("Найти USB-накопители"); refresh.setOnClickListener(v->scan()); root.addView(refresh);
  list=new LinearLayout(this); list.setOrientation(1); root.addView(list);
  ScrollView scroll=new ScrollView(this); status=new TextView(this); status.setTextIsSelectable(true); scroll.addView(status); root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1)); setContentView(root);
  IntentFilter f=new IntentFilter(PERM); if(Build.VERSION.SDK_INT>=33) registerReceiver(receiver,f,Context.RECEIVER_NOT_EXPORTED); else registerReceiver(receiver,f);
  scan();
 }
 void say(String s){runOnUiThread(()->status.setText(s));}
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
 void confirm(UsbDevice d){if(busy)return; new AlertDialog.Builder(this).setTitle("УДАЛЕНИЕ ДАННЫХ")
  .setMessage("Тест перезапишет блоки выбранного внешнего USB-устройства. Файлы и разделы могут быть уничтожены, даже если карта окажется исправной. Убедитесь, что она извлечена программно и резервная копия сделана.")
  .setNegativeButton("Отмена",null).setPositiveButton("Уничтожить данные и проверить",(a,b)->start(d)).show();}
 void start(UsbDevice d){if(busy)return; busy=true; refresh.setEnabled(false); for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).setEnabled(false);
  new Thread(()->{try(Bot bot=new Bot(usb,d)){runProbe(bot);}catch(Exception e){say("Тест прерван: "+e.getMessage()+"\nЁмкость не установлена. Записанные блоки могли повредить данные.");}finally{runOnUiThread(()->{busy=false;refresh.setEnabled(true);for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).setEnabled(true);});}}).start();
 }
 static byte[] pattern(long seed,long lba,int bytes){byte[] b=new byte[bytes];new Random(seed^Long.rotateLeft(lba*0x9E3779B97F4A7C15L,23)).nextBytes(b);return b;}
 static String gb(long b){return String.format(Locale.US,"%.2f ГБ / %.2f ГиБ",b/1e9,b/1073741824.0);}
 void runProbe(Bot bot)throws Exception{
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
  long seed=new SecureRandom().nextLong();int i=0; say("Заявлено: "+gb(size)+"\nКонтрольных блоков: "+points.size()+"\nЗапись…");
  for(long p:points.descendingSet()){bot.rw(p,blocks,pattern(seed,p,blocks*sector),false);if(++i%16==0)say("Заявлено: "+gb(size)+"\nЗапись: "+i+" / "+points.size());}
  // Require an explicit cache flush before verification; do not report success on failure.
  bot.cmd(new byte[]{0x35,0,0,0,0,0,0,0,0,0},new byte[0],false);
  int bad=0,good=0;long firstBad=-1;StringBuilder detail=new StringBuilder();i=0;
  for(long p:points){byte[] got=bot.rw(p,blocks,new byte[blocks*sector],true);if(Arrays.equals(got,pattern(seed,p,blocks*sector)))good++;else{bad++;if(firstBad<0)firstBad=p;if(bad<=8)detail.append("\nНесовпадение: ").append(gb(p*sector));}if(++i%16==0)say("Проверка: "+i+" / "+points.size()+"\nОшибок данных: "+bad);}
  String s="Заявлено: "+gb(size)+"\nКонтрольных блоков: "+points.size()+"\nСовпало: "+good+"\nНе совпало: "+bad;
  if(bad>0)s+="\nОБНАРУЖЕНО ПОВРЕЖДЕНИЕ ИЛИ ПОДДЕЛЬНАЯ ЁМКОСТЬ.\nПервый несовпавший адрес: "+gb(firstBad*sector)+" (не обязательно реальная ёмкость)."+detail;
  else s+="\nВыборочная проверка пройдена. Подлинность всей ёмкости НЕ доказана: требуется полный тест.";
  say(s+"\n\nТестовые записи не восстановлены. Переподключите и отформатируйте карту перед использованием.");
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
   if(sig!=0x53425355||rt!=t||res!=0||st!=0)throw new IOException("SCSI 0x"+Integer.toHexString(cdb[0]&255)+" status "+st+" residue "+res);
   return data;
  }
  byte[] rw(long p,int n,byte[] b,boolean read)throws IOException{
   ByteBuffer c=ByteBuffer.allocate(10).order(ByteOrder.BIG_ENDIAN);c.put((byte)(read?0x28:0x2a)).put((byte)0).putInt((int)p).put((byte)0).putShort((short)n).put((byte)0);return cmd(c.array(),b,read);
  }
  public void close(){if(conn!=null){try{conn.releaseInterface(iface);}finally{conn.close();}}}
 }
 @Override public void onDestroy(){unregisterReceiver(receiver);super.onDestroy();}
}