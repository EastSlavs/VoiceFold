package cn.voicefold.app;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import java.io.*;
import java.util.*;
import static cn.voicefold.app.AudioFiles.*;

public final class ExportService extends Service {
    static final String PREF="voice", CHANNEL="exports";
    static final int NOTE=46;
    static class Job {
        final Uri input,tree;
        final String original;
        final int[] args;
        volatile String message="准备导出";
        volatile int percent=-1;
        volatile boolean cancel,finished;
        volatile String failure;
        long[] stats;
        final ArrayList<Saved> saved=new ArrayList<>();
        Job(Uri source,Uri folder,String name,int[] options){
            input=source;tree=folder;original=name;args=options.clone();
        }
    }
    static volatile Job current;
    private Job running;
    private NotificationManager nm;
    private long lastUpdate;
    private PowerManager.WakeLock lock;
    static boolean busy(){ Job j=current;return j!=null&&!j.finished; }

    static void start(Context c, Job j){
        if(busy())return;
        current=j;
        Intent i=new Intent(c,ExportService.class).setAction("EXPORT");
        try{ c.startForegroundService(i); }
        catch(RuntimeException e){ j.failure="无法启动后台导出，请保持应用在前台后重试。";j.finished=true; }
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public void onCreate(){
        super.onCreate();
        nm=getSystemService(NotificationManager.class);
        NotificationChannel channel=new NotificationChannel(CHANNEL,"录音导出",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);nm.createNotificationChannel(channel);
    }
    Notification notification(Job j){
        PendingIntent show=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent cancel=PendingIntent.getService(this,1,new Intent(this,ExportService.class)
            .setAction("CANCEL"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL)
            .setContentTitle("录音轻压 · 正在导出").setSmallIcon(R.drawable.notify)
            .setContentText(j.message).setProgress(100,Math.max(0,j.percent),j.percent<0)
            .setOnlyAlertOnce(true).setOngoing(true).setContentIntent(show)
            .addAction(new Notification.Action.Builder(null,"取消导出",cancel).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null && "CANCEL".equals(intent.getAction())){
            if(running!=null)running.cancel=true;else stopSelf();
            return START_NOT_STICKY;
        }
        if(running!=null)return START_NOT_STICKY;
        Job j=current;
        if(j==null||j.finished){stopSelf();return START_NOT_STICKY;}
        running=j;
        try{
            if(Build.VERSION.SDK_INT>=35)startForeground(NOTE,notification(j),ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING);
            else if(Build.VERSION.SDK_INT>=29)startForeground(NOTE,notification(j),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(NOTE,notification(j));
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"VoiceFold:Export");
            lock.acquire(6L*3600000L);
            new Thread(()->work(j),"VoiceFold-export").start();
        }catch(RuntimeException ex){
            j.failure=reason(ex);end(j);
        }
        return START_NOT_STICKY;
    }
    private void end(Job j){
        if(lock!=null && lock.isHeld())lock.release();
        stopForeground(STOP_FOREGROUND_REMOVE);
        running=null;
        j.finished=true;
        stopSelf();
    }
    @Override public void onTimeout(int startId,int type){
        if(running!=null)running.cancel=true;
        stopSelf();
    }
    @Override public void onDestroy(){
        if(running!=null)running.cancel=true;
        if(lock!=null && lock.isHeld())lock.release();
        super.onDestroy();
    }
    private void report(Job j,int percent,String msg){
        j.percent=percent;j.message=msg;
        long now=SystemClock.elapsedRealtime();
        if(now-lastUpdate>900){
            lastUpdate=now;
            try{nm.notify(NOTE,notification(j));}catch(RuntimeException ignored){}
        }
    }
    private static void check(Job j) throws IOException {
        if(j.cancel)throw new IOException("已取消导出");
    }
    private void work(Job j){
        ContentResolver cr=getContentResolver();
        File dir=new File(getCacheDir(),"processing");
        ArrayList<Uri> created=new ArrayList<>();
        try {
            erase(dir);
            if(!dir.mkdirs()&&!dir.isDirectory())throw new IOException("无法建立临时目录");
            check(j);
            try(ParcelFileDescriptor original=cr.openFileDescriptor(j.input,"r")){
                if(original==null)throw new IOException("无法打开录音");
                if(original.getStatSize()>0){
                    process(j,original,dir);
                }else{
                    // A provider may return a pipe. Materialize only for non-seekable sources.
                    report(j,-1,"正在读取录音");
                    File temp=new File(dir,"input.bin");
                    try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(original);
                        OutputStream out=new FileOutputStream(temp)){
                        byte[] b=new byte[262144];int n;
                        while((n=in.read(b))!=-1){check(j);out.write(b,0,n);}
                    }
                    try(ParcelFileDescriptor local=ParcelFileDescriptor.open(temp,ParcelFileDescriptor.MODE_READ_ONLY)){
                        process(j,local,dir);
                    }
                    temp.delete();
                }
            }
            check(j);
            int parts=(int)j.stats[2], fmt=j.args[0];
            long total=0,written=0;
            for(int i=1;i<=parts;i++){
                File f=new File(dir,i+"."+EXT[fmt]);
                if(f.length()<1 || f.length()>=j.args[1]*1000000L)throw new IOException("文件大小校验未通过，请重试。");
                total+=f.length();
            }
            String base=stem(j.original);
            Uri parent=parent(j.tree);
            // Reserve a fresh base for the entire set, never open an existing file for output.
            Set<String> names=new HashSet<>();
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(j.tree,DocumentsContract.getTreeDocumentId(j.tree));
            try(android.database.Cursor c=cr.query(children,new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME},null,null,null)){
                if(c!=null)while(c.moveToNext()){check(j);String n=c.getString(0);if(n!=null)names.add(n.toLowerCase(Locale.ROOT));}
            }catch(UnsupportedOperationException ignored){}
            String root=base;
            for(int suffix=2;clash(names,root,parts,fmt);suffix++)root=base+" ("+suffix+")";
            byte[] b=new byte[262144];
            for(int i=1;i<=parts;i++){
                check(j);
                File f=new File(dir,i+"."+EXT[fmt]);
                String label=title(root,i,parts,fmt);
                String status="正在保存第 "+i+" / "+parts+" 个文件";
                report(j,90+(int)(written*9/total),status);
                Uri u=DocumentsContract.createDocument(cr,parent,MIME[fmt],label);
                if(u==null)throw new IOException("无法写入，请重新选择可用的导出目录。");
                if(u.equals(j.input) || (Objects.equals(u.getAuthority(),j.input.getAuthority()) &&
                    DocumentsContract.isDocumentUri(this,j.input) &&
                    DocumentsContract.getDocumentId(u).equals(DocumentsContract.getDocumentId(j.input))))
                    throw new IOException("目标与原录音相同，请更换目录");
                created.add(u);
                long actual=0;
                try(InputStream in=new FileInputStream(f); OutputStream out=cr.openOutputStream(u,"w")){
                    if(out==null)throw new IOException("导出目录不可写，请重新选择。");
                    int n;
                    while((n=in.read(b))!=-1){
                        check(j);out.write(b,0,n);actual+=n;written+=n;
                        if((actual&2097151)==0)report(j,90+(int)(written*9/total),status);
                    }
                    out.flush();
                }
                if(actual!=f.length())throw new IOException("写入不完整，请检查手机空间。");
                try(android.database.Cursor c=cr.query(u,new String[]{android.provider.OpenableColumns.DISPLAY_NAME,android.provider.OpenableColumns.SIZE},null,null,null)){
                    if(c!=null && c.moveToFirst()){
                        if(!c.isNull(0))label=c.getString(0);
                        if(!c.isNull(1) && c.getLong(1)>=0 && c.getLong(1)!=actual)
                            throw new IOException("导出文件大小异常，请检查手机存储空间。");
                    }
                }catch(UnsupportedOperationException ignored){}
                j.saved.add(new Saved(u,label,actual));
                f.delete();
            }
            check(j);j.message="导出完成";j.percent=100;
        }catch(Throwable e){
            j.failure=j.cancel?"已取消导出":reason(e);
            boolean clean=true;
            for(Uri u:created){
                try{if(!DocumentsContract.deleteDocument(cr,u))clean=false;}catch(Exception ex){clean=false;}
            }
            if(!clean)j.failure+="\n有未完成的文件，请检查导出目录。";
            j.saved.clear();
        }finally{
            erase(dir);
            new Handler(Looper.getMainLooper()).post(()->end(j));
        }
    }
    static boolean clash(Set<String> names,String base,int count,int fmt){
        for(int i=1;i<=count;i++)if(names.contains(title(base,i,count,fmt).toLowerCase(Locale.ROOT)))return true;
        return false;
    }
    static String title(String base,int i,int count,int fmt){
        return base+(count==1?"_轻压":String.format(Locale.US,"_%03d",i))+"."+EXT[fmt];
    }
    private void process(Job j,ParcelFileDescriptor p,File dir)throws IOException{
        report(j,-1,"正在分析音频");
        j.stats=Engine.run(p.getFd(),dir.getAbsolutePath(),j.args,(position,total,parts)->{
            int pc=total>0?(int)Math.min(89,position*90/total):-1;
            String status=(j.args[5]>0?"剪静音并转换":"正在转换")+"  "+time(position)+(total>0?" / "+time(total):"");
            if(parts>1)status+="  ·  第 "+parts+" 段";
            report(j,pc,status);
            return !j.cancel;
        });
    }
}
