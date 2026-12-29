package pl.chreditor.toyota;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Offline WebView UI, native RFCOMM / explicit UART GATT transport.
 * All UI and GATT state transitions use the main thread.
 * Vehicle traffic is restricted independently of the JavaScript allowlist.
 */
public final class MainActivity extends Activity {
    private static final UUID SPP=UUID.fromString("00001101-0000-1000-8000-00805f9b34fb");
    private static final UUID CCCD=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");
    private static final int PERMISSIONS=21, ENABLE_BT=22, IMPORT_FILE=23, EXPORT_FILE=24;
    private static final int MAX_FILE=16*1024*1024;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newCachedThreadPool();
    private WebView web;
    private BluetoothAdapter adapter;
    private Session active;
    // Only the adapter explicitly selected in this running Activity can be re-used.
    private BluetoothDevice lastDevice;
    private boolean lastBle;
    private UUID lastService,lastWrite,lastNotify;
    private volatile boolean foreground;
    private ValueCallback<Uri[]> fileCallback;
    private byte[] exportBytes;
    private boolean exportBusy;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        BluetoothManager bm=(BluetoothManager)getSystemService(BLUETOOTH_SERVICE);
        adapter=bm==null?null:bm.getAdapter();
        FrameLayout root=new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(13,18,24));
        web=new WebView(this);
        root.addView(web,new FrameLayout.LayoutParams(-1,-1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            if(Build.VERSION.SDK_INT>=30){
                android.graphics.Insets a=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(a.left,a.top,a.right,a.bottom);
            } else v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
        WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setBlockNetworkLoads(true);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
            @Override public boolean shouldOverrideUrlLoading(WebView w,String url){return true;}
        });
        web.setWebChromeClient(new WebChromeClient(){
            @Override public boolean onShowFileChooser(WebView w,ValueCallback<Uri[]> cb,FileChooserParams p){
                if(fileCallback!=null)fileCallback.onReceiveValue(null);
                fileCallback=cb;
                try{
                    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*"); i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(i,IMPORT_FILE);
                }catch(Exception e){fileCallback=null;cb.onReceiveValue(null);toast("Nie można otworzyć wyboru pliku.");}
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(),"NativeBridge");
        web.loadUrl("file:///android_asset/index.html");
    }
    @Override protected void onStart(){super.onStart();foreground=true;}
    @Override protected void onStop(){foreground=false;if(active!=null)end(active,"closed","Aplikacja opuściła pierwszy plan. Bluetooth rozłączony.");super.onStop();}
    @Override protected void onDestroy(){
        if(active!=null)end(active,"closed","Aplikacja zamknięta.");
        if(fileCallback!=null){fileCallback.onReceiveValue(null);fileCallback=null;}
        io.shutdownNow();
        if(web!=null){web.removeJavascriptInterface("NativeBridge");web.destroy();web=null;}
        super.onDestroy();
    }
    private void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    private void emit(Session s,String type,String value){
        if(web!=null) web.evaluateJavascript("window.nativeEvent&&window.nativeEvent("+s.id+","+JSONObject.quote(type)+","+JSONObject.quote(value)+")",null);
    }
    private void status(Session s,String msg){if(active==s)emit(s,"status",msg);}
    private static String detail(Throwable e){return e.getMessage()!=null?e.getMessage():e.getClass().getSimpleName();}
    private boolean current(Session s){return active==s&&!s.closed;}
    private final class Session{
        final int id; final boolean ble; final UUID service,write,notify; boolean reuse=false;
        volatile boolean closed=false; boolean ready=false;
        volatile BluetoothSocket socket; volatile OutputStream output;
        BluetoothGatt gatt; BluetoothGattCharacteristic tx; boolean withResponse,writeBusy; String queued;
        BluetoothLeScanner scanner; ScanCallback scanCallback; AlertDialog dialog;
        final DtcClearGuard clearGuard=new DtcClearGuard(); AlertDialog clearDialog;
        final List<BluetoothDevice> devices=new ArrayList<>();
        final Set<String> seen=new HashSet<>();
        ArrayAdapter<String> rows;
        Session(int id,boolean ble,UUID service,UUID write,UUID notify){
            this.id=id;this.ble=ble;this.service=service;this.write=write;this.notify=notify;
        }
    }
    public final class Bridge {
        @JavascriptInterface public void connect(int id,String mode,String service,String write,String notify){
            startConnect(id,mode,service,write,notify,false);
        }
        @JavascriptInterface public void reconnect(int id,String mode,String service,String write,String notify){
            startConnect(id,mode,service,write,notify,true);
        }
        private void startConnect(int id,String mode,String service,String write,String notify,boolean reuse){
            main.post(()->{
                Session s;
                try{
                    if(!"classic".equals(mode)&&!"ble".equals(mode))throw new IllegalArgumentException("Nieznany transport.");
                    boolean ble="ble".equals(mode);
                    s=new Session(id,ble,ble?UUID.fromString(service):null,ble?UUID.fromString(write):null,ble?UUID.fromString(notify):null);
                }catch(Exception e){emit(new Session(id,false,null,null,null),"error","Niepoprawny profil Bluetooth.");return;}
                if(!foreground){emit(s,"error","Aplikacja nie jest na pierwszym planie.");return;}
                s.reuse=reuse;
                if(reuse&&(lastDevice==null||lastBle!=s.ble||!Objects.equals(lastService,s.service)||!Objects.equals(lastWrite,s.write)||!Objects.equals(lastNotify,s.notify))){
                    emit(s,"error","Poprzedni adapter nie jest dostępny. Wybierz urządzenie ponownie.");return;
                }
                if(active!=null)end(active,"closed","Poprzednie połączenie zamknięte.");
                active=s;
                main.postDelayed(()->{if(current(s)&&!s.ready)end(s,"error","Przekroczono czas łączenia.");},60000);
                prepare(s);
            });
        }
        @JavascriptInterface public void close(int id){main.post(()->{if(active!=null&&active.id==id)end(active,"closed","Rozłączono Bluetooth.");});}
        @JavascriptInterface public void send(int id,String cmd){
            main.post(()->{
                Session s=active;
                if(s==null||s.id!=id||!current(s))return;
                if(!foreground||!s.ready||!ReadCommandPolicy.allowed(cmd,s.clearGuard.canProtocol())){
                    end(s,"error","Polecenie odrzucone przez warstwę natywną.");return;
                }
                if(s.clearDialog!=null){end(s,"error","Najpierw zakończ potwierdzenie kasowania.");return;}
                dispatch(s,cmd);
            });
        }
        @JavascriptInterface public void confirmClear(int id){
            main.post(()->{
                Session s=active;if(s==null||s.id!=id||!current(s))return;
                s.clearGuard.revoke();
                if(!foreground||!s.ready||s.clearDialog!=null||!s.clearGuard.eligible(SystemClock.elapsedRealtime())){
                    emit(s,"clear-denied","Brak aktualnego, poprawnego odczytu zapisanych kodów CAN.");return;
                }
                s.clearDialog=new AlertDialog.Builder(MainActivity.this)
                    .setTitle("Kasowanie kodów usterek OBD-II")
                    .setMessage("Tylko po usunięciu przyczyny usterki. Operacja może usunąć kody i dane zamrożonej ramki oraz zresetować monitory emisji. Kody permanentne mogą pozostać.\n\nPotwierdzam: pojazd stoi, wybierak w P, hamulec postojowy włączony, zapłon w trybie ON, silnik wyłączony i kontrolka READY zgaszona. 0 obr/min nie potwierdza READY OFF. Jeśli nie możesz potwierdzić READY OFF, anuluj. Zgadzam się na JEDNORAZOWE żądanie kasowania standardowych błędów OBD-II.")
                    .setNegativeButton("Anuluj",(dialog,which)->{if(current(s)){s.clearDialog=null;s.clearGuard.revoke();emit(s,"clear-denied","Anulowano.");}})
                    .setPositiveButton("Potwierdzam kasowanie",(dialog,which)->{
                        if(current(s)){s.clearDialog=null;boolean ok=foreground&&s.clearGuard.approve(SystemClock.elapsedRealtime());emit(s,ok?"clear-approved":"clear-denied",ok?"":"Skan utracił ważność.");}
                    })
                    .setOnCancelListener(dialog->{if(current(s)){s.clearDialog=null;s.clearGuard.revoke();emit(s,"clear-denied","Anulowano.");}}).create();
                s.clearDialog.show();
                final AlertDialog prompt=s.clearDialog;
                main.postDelayed(()->{if(current(s)&&s.clearDialog==prompt){s.clearDialog=null;prompt.dismiss();s.clearGuard.revoke();emit(s,"clear-denied","Czas potwierdzenia minął.");}},58000);
            });
        }
        @JavascriptInterface public void clearDtc(int id){
            main.post(()->{
                Session s=active;if(s==null||s.id!=id||!current(s))return;
                // 04 never enters the normal send() allowlist. Consume the native grant once.
                boolean allowed=s.clearGuard.consume(SystemClock.elapsedRealtime());
                if(!foreground||!s.ready||s.clearDialog!=null||!allowed||s.writeBusy||s.queued!=null){
                    emit(s,"clear-rejected","Kasowanie zablokowane: wymagane potwierdzenie oraz świeże 0 km/h i 0 obr/min; port musi być bezczynny.");return;
                }
                // No queued 04. This is the only path which can dispatch it.
                dispatch(s,"04");
            });
        }
        @JavascriptInterface public void saveFile(String name,String mime,String base64){
            if(base64==null||base64.length()>((MAX_FILE+2)/3)*4){main.post(()->toast("Plik przekracza 16 MiB."));return;}
            main.post(()->{
                if(exportBusy){toast("Inny eksport jest w toku.");return;}
                try{
                    byte[] data=android.util.Base64.decode(base64,android.util.Base64.DEFAULT);
                    if(data.length>MAX_FILE)throw new IllegalArgumentException("Plik przekracza limit.");
                    exportBusy=true;
                    if(Build.VERSION.SDK_INT>=29){saveInDownloads(name,mime,data);return;}
                    exportBytes=data;
                    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType(mime!=null&&mime.startsWith("text/csv")?"text/csv": "application/json".equals(mime)?"application/json":"application/octet-stream");
                    i.putExtra(Intent.EXTRA_TITLE,name==null?"ToyotaCHR_export":name.replaceAll("[/\\\\]","_"));
                    startActivityForResult(i,EXPORT_FILE);
                }catch(Exception e){exportBusy=false;exportBytes=null;toast("Eksport nieudany: "+detail(e));}
            });
        }
    }
    private void saveInDownloads(String name,String mime,byte[] data){
        final String filename=(name==null?"ToyotaCHR_export":name.replaceAll("[/\\\\]","_"));
        final String type=mime!=null&&mime.startsWith("text/csv")?"text/csv":"application/json".equals(mime)?"application/json":"application/octet-stream";
        io.execute(()->{
            Uri uri=null;String msg;
            try{
                ContentValues values=new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME,filename);
                values.put(MediaStore.Downloads.MIME_TYPE,type);
                values.put(MediaStore.Downloads.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Toyota CHR Editor");
                values.put(MediaStore.Downloads.IS_PENDING,1);
                uri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                if(uri==null)throw new IOException("Nie utworzono pliku.");
                try(OutputStream output=getContentResolver().openOutputStream(uri,"w")){
                    if(output==null)throw new IOException("Brak strumienia pliku.");
                    output.write(data);
                }
                ContentValues done=new ContentValues();done.put(MediaStore.Downloads.IS_PENDING,0);
                if(getContentResolver().update(uri,done,null,null)!=1)throw new IOException("Nie opublikowano pliku.");
                msg="Zapisano w Pobrane/Toyota CHR Editor: "+filename;
            }catch(Exception e){
                if(uri!=null)try{getContentResolver().delete(uri,null,null);}catch(Exception ignored){}
                msg="Błąd zapisu: "+detail(e);
            }
            final String result=msg;main.post(()->{exportBusy=false;toast(result);});
        });
    }
    private void dispatch(Session s,String cmd){
        if(!s.clearGuard.begin(cmd)){end(s,"error","Poprzednie polecenie oczekuje na odpowiedź.");return;}
        if(s.ble)sendBle(s,cmd);else{
            final OutputStream out=s.output;
            if(out==null){end(s,"error","Nieotwarty strumień Bluetooth.");return;}
            final long deadline=SystemClock.elapsedRealtime()+1500;
            io.execute(()->{
                try{
                    if(s.closed)return;
                    if(!foreground||("04".equals(cmd)&&SystemClock.elapsedRealtime()>deadline)){
                        main.post(()->{if(current(s))end(s,"error","Polecenie odrzucone po utracie aktualności.");});return;
                    }
                    out.write((cmd+"\r").getBytes(StandardCharsets.US_ASCII));out.flush();
                }catch(Exception ex){main.post(()->{if(current(s))end(s,"error","Błąd zapisu: "+detail(ex));});}
            });
        }
    }
    private void receive(Session s,String chunk){
        if(!current(s))return;
        s.clearGuard.receive(chunk,SystemClock.elapsedRealtime());
        emit(s,"data",chunk);
    }
    private void prepare(Session s){
        if(!current(s))return;
        if(adapter==null){end(s,"error","Urządzenie nie ma Bluetooth.");return;}
        List<String> missing=new ArrayList<>();
        if(Build.VERSION.SDK_INT>=31){
            if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            if(s.ble&&checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED)missing.add(Manifest.permission.BLUETOOTH_SCAN);
        }else if(s.ble&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if(!missing.isEmpty()){
            if(s.reuse){end(s,"error","Brak uprawnień Bluetooth. Wybierz adapter ponownie.");return;}
            requestPermissions(missing.toArray(new String[0]),PERMISSIONS);return;
        }
        try{
            if(!adapter.isEnabled()){
                if(s.reuse){end(s,"error","Bluetooth jest wyłączony. Włącz go i wybierz adapter.");return;}
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE_BT);return;
            }
            if(s.reuse){
                if(s.ble)openBle(s,lastDevice);else openClassic(s,lastDevice);
            }else choose(s);
        }catch(Exception ex){end(s,"error","Bluetooth: "+detail(ex));}
    }
    @Override public void onRequestPermissionsResult(int req,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(req,permissions,grants);
        if(req!=PERMISSIONS||active==null)return;
        for(int g:grants)if(g!=PackageManager.PERMISSION_GRANTED){end(active,"error","Nie udzielono uprawnień Bluetooth.");return;}
        if(grants.length==0){end(active,"error","Nie udzielono uprawnień Bluetooth.");return;}
        prepare(active);
    }
    @Override protected void onActivityResult(int req,int result,Intent data){
        super.onActivityResult(req,result,data);
        if(req==ENABLE_BT&&active!=null){if(result==RESULT_OK)prepare(active);else end(active,"error","Bluetooth nie został włączony.");}
        else if(req==IMPORT_FILE&&fileCallback!=null){
            ValueCallback<Uri[]> cb=fileCallback;fileCallback=null;
            cb.onReceiveValue(result==RESULT_OK&&data!=null&&data.getData()!=null?new Uri[]{data.getData()}:null);
        }else if(req==EXPORT_FILE){
            byte[] bytes=exportBytes;exportBytes=null;
            if(result!=RESULT_OK||data==null||data.getData()==null||bytes==null){exportBusy=false;toast("Anulowano zapis.");return;}
            final Uri uri=data.getData();
            io.execute(()->{
                String msg;
                try(OutputStream output=getContentResolver().openOutputStream(uri,"wt")){
                    if(output==null)throw new IOException("Nie można otworzyć pliku.");
                    output.write(bytes);msg="Plik zapisany.";
                }catch(Exception e){msg="Błąd zapisu: "+detail(e);}
                String text=msg;main.post(()->{exportBusy=false;toast(text);});
            });
        }
    }
    private void choose(Session s){
        if(!current(s))return;
        s.rows=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<>());
        if(!s.ble){
            for(BluetoothDevice d:adapter.getBondedDevices())addDevice(s,d,null);
            if(s.devices.isEmpty()){end(s,"error","Brak sparowanych urządzeń. Sparuj adapter w ustawieniach Androida i spróbuj ponownie.");return;}
        }
        s.dialog=new AlertDialog.Builder(this)
            .setTitle(s.ble?"Wybierz adapter BLE (skan do 12 s)":"Wybierz sparowany adapter SPP")
            .setAdapter(s.rows,(dialog,pos)->{
                if(!current(s)||pos>=s.devices.size())return;
                BluetoothDevice device=s.devices.get(pos);s.dialog=null;stopScan(s);
                lastDevice=device;lastBle=s.ble;lastService=s.service;lastWrite=s.write;lastNotify=s.notify;
                if(s.ble)openBle(s,device);else openClassic(s,device);
            }).setNegativeButton("Anuluj",(dialog,which)->{if(current(s))end(s,"error","Anulowano wybór adaptera.");})
            .setOnCancelListener(dialog->{if(current(s))end(s,"error","Anulowano wybór adaptera.");}).create();
        s.dialog.show();
        if(s.ble){
            s.scanner=adapter.getBluetoothLeScanner();
            if(s.scanner==null){end(s,"error","Skaner BLE niedostępny.");return;}
            s.scanCallback=new ScanCallback(){
                @Override public void onScanResult(int type,ScanResult r){
                    String name=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();
                    main.post(()->{if(current(s)&&s.scanCallback==this)addDevice(s,r.getDevice(),name);});
                }
                @Override public void onScanFailed(int code){main.post(()->{if(current(s))end(s,"error","Skan BLE nieudany (kod "+code+").");});}
            };
            try{
                s.scanner.startScan(s.scanCallback);status(s,"Skanowanie Bluetooth Low Energy…");
                main.postDelayed(()->{if(current(s)&&s.scanCallback!=null){stopScan(s);status(s,s.devices.isEmpty()?"Nie wykryto urządzeń BLE. Anuluj i sprawdź adapter.":"Skan zakończony. Wybierz właściwy adapter.");}},12000);
            }catch(Exception ex){end(s,"error","Skan BLE: "+detail(ex));}
        }
    }
    private void addDevice(Session s,BluetoothDevice d,String advertised){
        try{
            String address=d.getAddress();
            if(!s.seen.add(address))return;
            String name=advertised!=null?advertised:d.getName();
            s.devices.add(d);s.rows.add((name==null||name.isEmpty()?"Urządzenie Bluetooth":name)+"\n"+address);
        }catch(SecurityException ex){if(current(s))end(s,"error","Brak uprawnień Bluetooth.");}
    }
    private void stopScan(Session s){
        ScanCallback cb=s.scanCallback;s.scanCallback=null;
        if(s.scanner!=null&&cb!=null)try{s.scanner.stopScan(cb);}catch(Exception ignored){}
        s.scanner=null;
    }
    private void openClassic(Session s,BluetoothDevice device){
        status(s,"Łączenie Bluetooth Classic…");
        main.postDelayed(()->{if(current(s)&&!s.ready)end(s,"error","Limit czasu połączenia SPP.");},15000);
        io.execute(()->{
            BluetoothSocket sock=null;
            try{
                sock=device.createRfcommSocketToServiceRecord(SPP);
                s.socket=sock;
                if(s.closed){sock.close();return;}
                sock.connect();
                if(s.closed){sock.close();return;}
                s.output=sock.getOutputStream();InputStream in=sock.getInputStream();
                main.post(()->{if(current(s))ready(s);});
                byte[] buffer=new byte[512];int n;
                while(!s.closed&&(n=in.read(buffer))!=-1){
                    String chunk=new String(buffer,0,n,StandardCharsets.US_ASCII);
                    main.post(()->{if(current(s))receive(s,chunk);});
                }
                main.post(()->{if(current(s))end(s,"closed","Strumień Bluetooth został zamknięty.");});
            }catch(Exception ex){main.post(()->{if(current(s))end(s,"error","SPP: "+detail(ex));});}
            finally{if(sock!=null)try{sock.close();}catch(IOException ignored){}}
        });
    }
    private void ready(Session s){if(current(s)&&!s.ready){s.ready=true;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);emit(s,"ready","");}}
    private void openBle(Session s,BluetoothDevice device){
        status(s,"Łączenie i weryfikacja profilu UART BLE…");
        main.postDelayed(()->{if(current(s)&&!s.ready)end(s,"error","Limit czasu profilu BLE.");},22000);
        try{
            s.gatt=device.connectGatt(this,false,new BluetoothGattCallback(){
                @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){
                    main.post(()->{
                        if(!current(s))return;
                        if(status!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){end(s,"error","BLE rozłączony (status "+status+").");return;}
                        if(state==BluetoothProfile.STATE_CONNECTED)try{if(!g.discoverServices())end(s,"error","Nie rozpoczęto odkrywania usług BLE.");}catch(Exception e){end(s,"error",detail(e));}
                    });
                }
                @Override public void onServicesDiscovered(BluetoothGatt g,int status){main.post(()->{if(current(s))configureBle(s,g,status);});}
                @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){
                    main.post(()->{if(current(s)&&CCCD.equals(d.getUuid())){if(status==BluetoothGatt.GATT_SUCCESS)ready(s);else end(s,"error","Nie włączono powiadomień BLE (status "+status+").");}});
                }
                private void data(BluetoothGattCharacteristic c,byte[] b){
                    if(b==null||!s.notify.equals(c.getUuid()))return;
                    final String chunk=new String(b,StandardCharsets.US_ASCII);
                    main.post(()->{if(current(s))receive(s,chunk);});
                }
                @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){data(c,c.getValue());}
                @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){data(c,value);}
                @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int status){
                    main.post(()->{if(!current(s)||!s.write.equals(c.getUuid()))return;
                        if(status!=BluetoothGatt.GATT_SUCCESS){end(s,"error","Błąd zapisu BLE: "+status);return;}
                        if(s.withResponse){s.writeBusy=false;String next=s.queued;s.queued=null;if(next!=null)sendBle(s,next);}
                    });
                }
            },BluetoothDevice.TRANSPORT_LE);
            if(s.gatt==null)end(s,"error","Nie utworzono połączenia BLE.");
        }catch(Exception e){end(s,"error","BLE: "+detail(e));}
    }
    private void configureBle(Session s,BluetoothGatt g,int status){
        try{
            if(status!=BluetoothGatt.GATT_SUCCESS)throw new IOException("Nie odczytano usług BLE.");
            BluetoothGattService svc=g.getService(s.service);
            if(svc==null)throw new IOException("Adapter nie ma wskazanej usługi UUID.");
            s.tx=svc.getCharacteristic(s.write);
            BluetoothGattCharacteristic rx=svc.getCharacteristic(s.notify);
            if(s.tx==null||rx==null)throw new IOException("Brak wskazanych charakterystyk UART.");
            int wp=s.tx.getProperties(),rp=rx.getProperties();
            s.withResponse=(wp&BluetoothGattCharacteristic.PROPERTY_WRITE)!=0;
            if(!s.withResponse&&(wp&BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)==0)throw new IOException("Charakterystyka nie obsługuje zapisu.");
            boolean notify=(rp&BluetoothGattCharacteristic.PROPERTY_NOTIFY)!=0;
            if(!notify&&(rp&BluetoothGattCharacteristic.PROPERTY_INDICATE)==0)throw new IOException("Charakterystyka nie obsługuje powiadomień.");
            BluetoothGattDescriptor d=rx.getDescriptor(CCCD);
            if(d==null||!g.setCharacteristicNotification(rx,true))throw new IOException("Brak konfiguracji powiadomień CCCD.");
            byte[] enable=notify?BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE:BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
            boolean ok;
            if(Build.VERSION.SDK_INT>=33)ok=g.writeDescriptor(d,enable)==BluetoothStatusCodes.SUCCESS;
            else{d.setValue(enable);ok=g.writeDescriptor(d);}
            if(!ok)throw new IOException("Nie rozpoczęto zapisu CCCD.");
        }catch(Exception e){end(s,"error","Profil BLE: "+detail(e));}
    }
    private void sendBle(Session s,String cmd){
        if(s.writeBusy){
            if("04".equals(cmd)){end(s,"error","Kasowanie nie może być kolejkowane.");return;}
            if(s.queued==null){s.queued=cmd;return;}
            end(s,"error","Kolejka BLE zajęta.");return;
        }
        try{
            if(s.gatt==null||s.tx==null)throw new IOException("UART BLE niegotowy.");
            int type=s.withResponse?BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT:BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
            byte[] bytes=(cmd+"\r").getBytes(StandardCharsets.US_ASCII);
            boolean ok;
            s.writeBusy=true;
            if(Build.VERSION.SDK_INT>=33)ok=s.gatt.writeCharacteristic(s.tx,bytes,type)==BluetoothStatusCodes.SUCCESS;
            else{s.tx.setWriteType(type);s.tx.setValue(bytes);ok=s.gatt.writeCharacteristic(s.tx);}
            if(!ok)throw new IOException("Nie rozpoczęto zapisu BLE.");
            // Some peripherals don't return write callbacks for WRITE_NO_RESPONSE.
            if(!s.withResponse)main.postDelayed(()->{if(current(s)){s.writeBusy=false;String next=s.queued;s.queued=null;if(next!=null)sendBle(s,next);}},150);
        }catch(Exception e){end(s,"error","Zapis BLE: "+detail(e));}
    }
    private void end(Session s,String type,String reason){
        if(active!=s)return;
        active=null;s.closed=true;s.ready=false;s.clearGuard.revoke();
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if(s.clearDialog!=null){s.clearDialog.dismiss();s.clearDialog=null;}
        stopScan(s);
        if(s.dialog!=null){s.dialog.dismiss();s.dialog=null;}
        if(s.socket!=null)try{s.socket.close();}catch(Exception ignored){}
        if(s.gatt!=null){try{s.gatt.disconnect();}catch(Exception ignored){}try{s.gatt.close();}catch(Exception ignored){}}
        emit(s,type,reason);
    }
}
