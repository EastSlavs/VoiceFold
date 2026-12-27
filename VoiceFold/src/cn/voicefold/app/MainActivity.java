package cn.voicefold.app;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static cn.voicefold.app.Ui.*;
import static cn.voicefold.app.AudioFiles.*;
import static cn.voicefold.app.ExportService.*;

public class MainActivity extends Activity {
    static final int PICK=100,FOLDER=101,NOTIFY=102;
    final Handler handler=new Handler(Looper.getMainLooper());
    final ExecutorService background=Executors.newSingleThreadExecutor();
    Ui u;
    SharedPreferences prefs;
    Uri source,tree;
    String original="",details="";
    int fmt,cap,db,seconds,keep,bitrate,channels,rate,split;
    boolean trim,inFront,awaitNotify;
    int selection=0;
    Job observed;
    TextView fileText,meta,folderLabel,sizeLabel,advLabel,trimLabel,change,listen,status,pct,submitText;
    LinearLayout content,actionbar,submit,progress,trimOptions;
    ProgressBar bar;
    TextView[] chips=new TextView[4];
    Switch toggle;
    ScrollView scroll;
    View hero,decoration;
    MediaPlayer player;
    Dialog playDialog;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        u=new Ui(this);prefs=getSharedPreferences(PREF,MODE_PRIVATE);
        fmt=prefs.getInt("fmt",0);cap=prefs.getInt("cap",95);
        trim=prefs.getBoolean("trim",false);db=prefs.getInt("db",-45);
        seconds=prefs.getInt("seconds",3);keep=prefs.getInt("keep",500);
        bitrate=prefs.getInt("bitrate",0);channels=prefs.getInt("channels",0);
        rate=prefs.getInt("rate",0);split=prefs.getInt("split",0);
        String path=prefs.getString("tree",null);
        if(path!=null)tree=Uri.parse(path);
        if(state!=null)awaitNotify=state.getBoolean("await",false);
        if(current!=null){
            source=current.input;original=current.original;tree=current.tree;
        }else if(state!=null && state.getString("source")!=null){
            source=Uri.parse(state.getString("source"));original=state.getString("name","");
        }
        draw();
        if(source!=null)load(source);else refresh();
        if(current==null)background.execute(()->{
            if(!busy() && current==null)erase(new File(getCacheDir(),"processing"));
        });
    }
    void save(){
        prefs.edit().putInt("fmt",fmt).putInt("cap",cap).putBoolean("trim",trim).putInt("db",db)
            .putInt("seconds",seconds).putInt("keep",keep).putInt("bitrate",bitrate)
            .putInt("channels",channels).putInt("rate",rate).putInt("split",split).apply();
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putBoolean("await",awaitNotify);
        if(source!=null){b.putString("source",source.toString());b.putString("name",original);}
    }
    @Override protected void onResume(){super.onResume();inFront=true;poll.run();}
    @Override protected void onPause(){inFront=false;handler.removeCallbacks(poll);super.onPause();}
    @Override protected void onStop(){closePlayer();super.onStop();}
    @Override protected void onDestroy(){
        background.shutdownNow();handler.removeCallbacksAndMessages(null);super.onDestroy();
    }

    void draw(){
        LinearLayout root=u.col();root.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
            root.setOnApplyWindowInsetsListener((v,ins)->{
                Insets i=ins.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(i.left,i.top,i.right,i.bottom);return ins;
            });
        }
        LinearLayout top=u.row();u.pad(top,21,8,9,5);
        Ui.Mark mark=u.icon(7,WHITE);u.pad(mark,6,6,6,6);mark.setBackground(u.round(ACCENT,11));
        u.add(top,mark,33,33);u.gap(top,10);u.grow(top,u.txt("录音轻压",23,INK,true));
        Ui.Mark info=u.icon(2,MUTED);u.pad(info,12,12,12,12);u.button(info,Color.TRANSPARENT,24);
        info.setContentDescription("关于录音轻压");info.setOnClickListener(v->about());u.add(top,info,48,48);
        u.add(root,top,MATCH,WRAP);
        scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);scroll.setFillViewport(true);
        content=u.col();u.pad(content,17,7,17,14);scroll.addView(content,new ScrollView.LayoutParams(MATCH,WRAP));
        root.addView(scroll,new LinearLayout.LayoutParams(MATCH,0,1));
        inputCard();
        u.gap(content,13);
        LinearLayout folder=u.row();u.button(folder,WHITE,20);u.pad(folder,16,15,14,15);
        Ui.Mark folderIcon=u.icon(1,ACCENT);u.pad(folderIcon,9,9,9,9);folderIcon.setBackground(u.round(LIGHT,13));
        u.add(folder,folderIcon,41,41);u.gap(folder,12);
        LinearLayout path=u.col();path.addView(u.txt("导出目录",16,INK,true));u.gap(path,5);
        folderLabel=u.txt("",13,MUTED,false);folderLabel.setSingleLine(true);folderLabel.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        u.add(path,folderLabel,MATCH,WRAP);u.grow(folder,path);u.gap(folder,8);u.add(folder,u.icon(0,MUTED),18,18);
        folder.setOnClickListener(v->pickFolder());
        u.add(content,folder,MATCH,WRAP);
        u.gap(content,13);
        LinearLayout panel=u.card();
        u.gap(panel,16);panel.addView(u.txt("输出格式",16,INK,true));u.gap(panel,12);
        LinearLayout formats=u.row();
        for(int i=0;i<4;i++){
            final int n=i;TextView chip=chips[i]=u.action(FORMATS[i],ACCENT,LIGHT);
            u.pad(chip,1,7,1,7);
            chip.setOnClickListener(v->{if(!busy()){fmt=n;save();refresh();}});
            if(i>0)u.gap(formats,7);
            u.grow(formats,chip);
        }
        u.add(panel,formats,MATCH,WRAP);u.gap(panel,15);u.rule(panel);
        sizeLabel=row(panel,"单个文件上限",v->sizeDialog());u.rule(panel);
        LinearLayout trimRow=u.row();trimRow.setMinimumHeight(u.dp(58));
        u.grow(trimRow,u.txt("剪除长静音",16,INK,true));
        toggle=new Switch(this);toggle.setContentDescription("剪除长静音");toggle.setChecked(trim);
        toggle.setOnCheckedChangeListener((v,checked)->{if(!busy()){trim=checked;save();refresh();}});
        trimRow.setOnClickListener(v->{if(!busy())toggle.toggle();});trimRow.addView(toggle);
        u.add(panel,trimRow,MATCH,WRAP);
        trimOptions=u.col();trimOptions.setOnClickListener(v->trimDialog());
        LinearLayout opts=u.row();u.button(opts,LIGHT,12);u.pad(opts,11,11,9,11);
        trimLabel=u.txt("",13,ACCENT,false);u.grow(opts,trimLabel);u.add(opts,u.icon(0,ACCENT),16,16);
        u.add(trimOptions,opts,MATCH,WRAP);u.gap(trimOptions,12);
        u.add(panel,trimOptions,MATCH,WRAP);u.rule(panel);
        advLabel=row(panel,"更多设置",v->advanced());
        u.add(content,panel,MATCH,WRAP);u.gap(content,11);
        TextView note=u.txt("超过上限自动分段，原录音保持不变。",13,MUTED,false);note.setGravity(Gravity.CENTER);
        u.add(content,note,MATCH,WRAP);
        LinearLayout bottom=u.col();bottom.setBackgroundColor(WHITE);u.pad(bottom,18,12,18,13);
        progress=u.col();LinearLayout line=u.row();status=u.txt("",13,INK,true);pct=u.txt("",13,ACCENT,true);
        u.grow(line,status);u.gap(line,5);line.addView(pct);u.add(progress,line,MATCH,WRAP);u.gap(progress,5);
        bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        u.add(progress,bar,MATCH,9);u.gap(progress,7);u.add(bottom,progress,MATCH,WRAP);
        submit=u.row();submit.setGravity(Gravity.CENTER);submit.setMinimumHeight(u.dp(54));u.pad(submit,9,10,9,10);
        u.add(submit,u.icon(3,WHITE),23,23);u.gap(submit,9);
        submitText=u.txt("导出",18,WHITE,true);submit.addView(submitText);
        submit.setOnClickListener(v->{if(busy())cancelDialog();else if(source==null)pick();else if(tree==null)pickFolder();else begin();});
        u.add(bottom,submit,MATCH,WRAP);u.add(root,bottom,MATCH,WRAP);setContentView(root);
    }
    TextView row(LinearLayout panel,String title,View.OnClickListener listener){
        LinearLayout r=u.row();r.setMinimumHeight(u.dp(58));u.pad(r,0,10,0,10);
        r.addView(u.txt(title,16,INK,true));u.gap(r,10);
        TextView value=u.txt("",14,MUTED,false);value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        u.grow(r,value);u.gap(r,6);u.add(r,u.icon(0,MUTED),16,16);r.setOnClickListener(v->{if(!busy())listener.onClick(v);});
        u.add(panel,r,MATCH,WRAP);return value;
    }

    void inputCard(){
        FrameLayout outer=new FrameLayout(this);hero=outer;
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff263cae,0xff3a58d8,0xff5277ee});
        bg.setCornerRadius(u.dp(23));u.paint(outer,bg);
        decoration=u.new Wave();
        FrameLayout.LayoutParams wave=new FrameLayout.LayoutParams(u.dp(129),u.dp(102),Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        wave.rightMargin=u.dp(12);outer.addView(decoration,wave);
        LinearLayout inner=u.col();u.pad(inner,19,20,19,20);inner.setGravity(Gravity.CENTER_VERTICAL);inner.setMinimumHeight(u.dp(132));
        fileText=u.txt("选择录音",22,WHITE,true);u.single(fileText);u.add(inner,fileText,MATCH,WRAP);
        u.gap(inner,8);meta=u.txt("",13,0xffe4ecff,false);meta.setMaxLines(2);meta.setEllipsize(TextUtils.TruncateAt.END);
        u.add(inner,meta,MATCH,WRAP);
        actionbar=u.row();u.pad(actionbar,0,14,0,0);
        change=u.action("更换录音",WHITE,0x26ffffff);listen=u.action("试听原音",WHITE,0x26ffffff);
        change.setOnClickListener(v->pick());listen.setOnClickListener(v->{if(!busy())play(source,original);});
        actionbar.addView(change);u.gap(actionbar,10);actionbar.addView(listen);u.add(inner,actionbar,MATCH,WRAP);
        outer.addView(inner,new FrameLayout.LayoutParams(MATCH,WRAP));
        outer.setOnClickListener(v->pick());
        u.add(content,outer,MATCH,WRAP);
    }
    void refresh(){
        boolean loaded=source!=null,working=busy();
        fileText.setText(loaded?(original.isEmpty()?"正在读取录音":original):"＋  选择录音");
        fileText.setTextSize(loaded?19:22);
        meta.setText(loaded?(details.isEmpty()?"读取音频信息中…":details):"WAV、MP3、M4A 等格式");
        u.pad(meta,0,0,loaded?0:98,0);
        decoration.setVisibility(loaded?View.GONE:View.VISIBLE);
        actionbar.setVisibility(loaded?View.VISIBLE:View.GONE);
        folderLabel.setText(tree==null?"选择保存位置":folder(tree));
        folderLabel.setTextColor(tree==null?ACCENT:MUTED);
        for(int i=0;i<4;i++){
            boolean on=i==fmt;
            u.button(chips[i],on?ACCENT:BG,12);
            chips[i].setTextColor(on?WHITE:0xff505f7b);chips[i].setSelected(on);
            chips[i].setContentDescription(LABELS[i]+(on?"，已选择":""));
        }
        sizeLabel.setText(cap+" MB");sizeLabel.setTextColor(ACCENT);
        trimOptions.setVisibility(trim?View.VISIBLE:View.GONE);
        trimLabel.setText("静音 ≥ "+seconds+" 秒，保留 "+durationLabel(keep)+" 秒  ·  "+db+" dB");
        advLabel.setText((fmt==3?"FLAC":bitrate==0?"自动码率":bitrate+" kbps")+(split==0?"":" · "+split+" 分钟"));
        toggle.setEnabled(!working);change.setEnabled(!working);listen.setEnabled(!working);
        progress.setVisibility(working?View.VISIBLE:View.GONE);
        submitText.setText(working?"取消导出":"导出");
        boolean ready=loaded&&tree!=null;
        submit.setEnabled(ready||working);
        submit.setAlpha(ready||working?1f:.55f);
        u.button(submit,working?0xff9d3648:ACCENT,17);
        submit.getChildAt(0).setVisibility(working?View.GONE:View.VISIBLE);
        submit.getChildAt(1).setVisibility(working?View.GONE:View.VISIBLE);
    }
    String durationLabel(int ms){return ms%1000==0?String.valueOf(ms/1000):String.valueOf(ms/1000.0);}
    void info(String title,String text){
        if(!isFinishing()&&!isDestroyed())new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("知道了",null).show();
    }
    void pick(){
        if(busy())return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(i,PICK);}catch(ActivityNotFoundException e){info("无法选择录音","请启用手机系统的文件管理器。");}
    }
    void pickFolder(){
        if(busy())return;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION|Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
        if(tree!=null)i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,parent(tree));
        try{startActivityForResult(i,FOLDER);}catch(ActivityNotFoundException e){info("无法选择目录","请启用手机系统的文件管理器。");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null||busy())return;
        Uri uri=data.getData();
        int grant=data.getFlags()&(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if(request==FOLDER){
            if((grant&Intent.FLAG_GRANT_WRITE_URI_PERMISSION)==0){info("目录不可写","请在手机内新建文件夹，选择后允许写入。");return;}
            Uri old=tree;tree=uri;
            try{
                getContentResolver().takePersistableUriPermission(uri,grant);
                prefs.edit().putString("tree",uri.toString()).apply();
            }catch(SecurityException e){
                prefs.edit().remove("tree").apply();
                Toast.makeText(this,"此目录仅本次授权有效",Toast.LENGTH_LONG).show();
            }
            if(old!=null&&!old.equals(uri))release(old,3);
            refresh();
        }else if(request==PICK){
            Uri old=source;
            try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException ignored){}
            if(old!=null&&!old.equals(uri))release(old,1);
            current=null;observed=null;original="";load(uri);
        }
    }
    void release(Uri uri,int grant){
        try{getContentResolver().releasePersistableUriPermission(uri,grant);}catch(Exception ignored){}
    }
    void load(Uri uri){
        int token=++selection;
        source=uri;details="";refresh();
        background.execute(()->{
            String n=AudioFiles.name(getContentResolver(),uri);
            String result="";
            try(ParcelFileDescriptor p=getContentResolver().openFileDescriptor(uri,"r")){
                if(p==null)throw new IOException("录音无法读取");
                if(p.getStatSize()>0){
                    long[] d=Engine.probe(p.getFd());
                    String rate=d[1]%1000==0?(d[1]/1000)+"":String.format(Locale.US,"%.1f",d[1]/1000.);
                    result=(d[0]>0?time(d[0])+"  ·  ":"")+size(d[3])+"  ·  "+rate+" kHz  ·  "+(d[2]==1?"单声道":d[2]==2?"双声道":d[2]+" 声道");
                }else result="导出时读取文件信息";
            }catch(Exception|LinkageError ex){result=reason(ex);}
            String description=result;
            handler.post(()->{if(!isDestroyed()&&token==selection){original=n;details=description;refresh();}});
        });
    }
    void begin(){
        if(source==null||tree==null||busy())return;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED && !prefs.getBoolean("asked",false)){
            prefs.edit().putBoolean("asked",true).apply();
            awaitNotify=true;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},NOTIFY);
            return;
        }
        execute();
    }
    @Override public void onRequestPermissionsResult(int req,String[] permissions,int[] results){
        super.onRequestPermissionsResult(req,permissions,results);
        if(req==NOTIFY&&awaitNotify){awaitNotify=false;execute();}
    }
    void execute(){
        if(source==null||tree==null||busy())return;
        int[] params={fmt,cap,fmt==3?0:bitrate,channels,fmt==2?48000:rate,trim?seconds*1000:0,keep,db,split*60};
        Job j=new Job(source,tree,original.isEmpty()?"录音":original,params);
        ExportService.start(this,j);observed=null;refresh();handler.removeCallbacks(poll);poll.run();
    }
    void cancelDialog(){
        Job j=current;if(j==null||j.finished)return;
        new AlertDialog.Builder(this).setTitle("取消本次导出？").setMessage("本次生成的文件将被清理，原录音不受影响。")
            .setNegativeButton("继续导出",null).setPositiveButton("取消导出",(d,w)->{if(!j.finished){j.cancel=true;submitText.setText("正在取消…");}}).show();
    }
    final Runnable poll=new Runnable(){
        @Override public void run(){
            if(!inFront)return;
            Job j=current;
            if(j==null)return;
            if(j.finished){
                if(observed==j)return;
                observed=j;refresh();
                if(j.failure!=null){
                    if(j.failure.equals("已取消导出"))Toast.makeText(MainActivity.this,j.failure,Toast.LENGTH_SHORT).show();
                    else info("未完成导出",j.failure);
                }else showResult(j);
                return;
            }
            progress.setVisibility(View.VISIBLE);status.setText(j.cancel?"正在清理临时文件…":j.message);
            int n=j.percent;bar.setIndeterminate(n<0);
            if(n>=0)bar.setProgress(n);pct.setText(n<0?"":n+"%");
            handler.postDelayed(this,220);
        }
    };

    LinearLayout dialogBox(){
        LinearLayout box=u.col();u.pad(box,22,13,22,4);return box;
    }
    ScrollView scrolling(View child){ScrollView s=new ScrollView(this);s.addView(child);return s;}
    void sizeDialog(){
        LinearLayout box=dialogBox();
        TextView hint=u.txt("每个文件严格小于所填上限。上传限制为 100 MB 时，建议使用 95 MB。",14,MUTED,false);
        box.addView(hint);u.gap(box,12);
        EditText input=new EditText(this);input.setText(String.valueOf(cap));input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});input.selectAll();input.setHint("1 至 100");
        LinearLayout r=u.row();u.grow(r,input);r.addView(u.txt("MB",16,INK,true));box.addView(r);
        LinearLayout choices=u.row();
        for(int n:new int[]{25,50,95,100}){
            TextView t=u.action(String.valueOf(n),ACCENT,LIGHT);u.pad(t,2,6,2,6);
            t.setOnClickListener(v->{input.setText(String.valueOf(n));input.selectAll();});
            if(n!=25)u.gap(choices,6);u.grow(choices,t);
        }
        u.gap(box,9);box.addView(choices);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("单个文件上限").setView(scrolling(box))
            .setPositiveButton("确定",null).setNegativeButton("取消",null).show();
        d.getButton(-1).setOnClickListener(v->{
            int n=0;try{n=Integer.parseInt(input.getText().toString());}catch(Exception ignored){}
            if(n<1||n>100){input.setError("请输入 1 至 100 的整数");return;}
            cap=n;save();refresh();d.dismiss();
        });
    }
    Spinner options(LinearLayout box,String label,int[] values,int current,String suffix,String zero,double divisor){
        u.gap(box,10);box.addView(u.txt(label,14,MUTED,true));
        Spinner spin=new Spinner(this,Spinner.MODE_DIALOG);spin.setPrompt(label);
        String[] names=new String[values.length];int selected=0;
        for(int i=0;i<values.length;i++){
            int n=values[i];if(n==current)selected=i;
            names[i]=n==0&&zero!=null?zero:(divisor==1?String.valueOf(n):durationLabel(n))+suffix;
        }
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names);
        spin.setAdapter(adapter);spin.setSelection(selected);u.add(box,spin,MATCH,48);
        return spin;
    }
    void trimDialog(){
        if(busy())return;
        LinearLayout box=dialogBox();box.addView(u.txt("轻声说话也可能被当作静音。担心误剪时，调低阈值或关闭此功能。",14,MUTED,false));
        int[] levels={-60,-55,-50,-45,-40,-35,-30};
        int[] spans={1,2,3,5,8,10,15},rests={0,200,300,500,800,1000,1500,2000};
        Spinner a=options(box,"静音阈值",levels,db," dB",null,1);
        Spinner b=options(box,"连续静音至少",spans,seconds," 秒",null,1);
        Spinner c=options(box,"每处保留",rests,keep," 秒","不保留",1000);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("剪除长静音").setView(scrolling(box)).setNegativeButton("取消",null)
            .setNeutralButton("恢复默认",(dlg,i)->{db=-45;seconds=3;keep=500;save();refresh();}).setPositiveButton("确定",null).show();
        d.getButton(-1).setOnClickListener(v->{
            int duration=spans[b.getSelectedItemPosition()],left=rests[c.getSelectedItemPosition()];
            if(left>=duration*1000){Toast.makeText(this,"保留时间需短于静音时长",Toast.LENGTH_LONG).show();return;}
            db=levels[a.getSelectedItemPosition()];seconds=duration;keep=left;save();refresh();d.dismiss();
        });
    }
    void advanced(){
        LinearLayout box=dialogBox();
        String[] messages={
            "M4A 采用 AAC 编码。自动模式按时长和文件上限选择人声码率。",
            "MP3 适合常见播放器。低采样率下最高码率为 160 kbps。",
            "Opus 适合长录音，输出采样率固定为 48 kHz。请确认接收方支持此格式。",
            "FLAC 体积较大，保留原录音采样率（最高 192 kHz）和最多 24 位精度。更改声道或采样率会改变音频。"};
        box.addView(u.txt(messages[fmt],14,MUTED,false));
        int[] rates={0,16000,24000,32000,44100,48000};
        int[] bits={0,32,48,64,80,96,112,128,160,192,256};
        int[] cuts={0,1,5,10,15,20,30,45,60,90,120};
        Spinner bit=fmt==3?null:options(box,"码率",bits,bitrate," kbps","自动",1);
        u.gap(box,9);box.addView(u.txt("声道",14,MUTED,true));
        Spinner ch=new Spinner(this,Spinner.MODE_DIALOG);ch.setPrompt("声道");
        ch.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,
            new String[]{"自动","单声道","双声道"}));ch.setSelection(channels);u.add(box,ch,MATCH,48);
        Spinner sr=fmt==2?null:options(box,"采样率",rates,rate," Hz","自动",1);
        Spinner cut=options(box,"每段最长时长",cuts,split," 分钟","仅按大小分段",1);
        new AlertDialog.Builder(this).setTitle("更多设置").setView(scrolling(box))
            .setNeutralButton("恢复默认",(d,i)->{bitrate=channels=rate=split=0;save();refresh();})
            .setNegativeButton("取消",null).setPositiveButton("确定",(d,i)->{
                if(bit!=null)bitrate=bits[bit.getSelectedItemPosition()];
                channels=ch.getSelectedItemPosition();
                if(sr!=null)rate=rates[sr.getSelectedItemPosition()];
                split=cuts[cut.getSelectedItemPosition()];save();refresh();
            }).show();
    }

    void showResult(Job j){
        long[] d=j.stats;int count=j.saved.size();
        LinearLayout box=dialogBox();
        long bytes=0;for(Saved s:j.saved)bytes+=s.bytes;
        String desc=time(d[1])+"  ·  "+size(bytes)+"  ·  "+LABELS[j.args[0]]+(d[3]>0?" "+d[3]+" kbps":"");
        box.addView(u.txt(desc,15,INK,true));u.gap(box,6);
        if(d[0]-d[1]>0){box.addView(u.txt("已剪除 "+durationLabel((int)Math.min(Integer.MAX_VALUE,d[0]-d[1]))+" 秒静音",14,TEAL,false));u.gap(box,6);}
        box.addView(u.txt(folder(j.tree),14,MUTED,false));u.gap(box,15);
        ListView list=new ListView(this);
        list.setAdapter(new BaseAdapter(){
            @Override public int getCount(){return j.saved.size();}
            @Override public Saved getItem(int n){return j.saved.get(n);}
            @Override public long getItemId(int n){return n;}
            @Override public View getView(int n,View view,ViewGroup parent){
                Saved file=getItem(n);LinearLayout line=u.row();u.pad(line,0,10,0,10);
                LinearLayout labels=u.col();labels.addView(u.txt(file.name,15,INK,true));u.gap(labels,3);
                labels.addView(u.txt(size(file.bytes),13,MUTED,false));u.grow(line,labels);
                u.gap(line,10);line.addView(u.txt("试听",14,ACCENT,true));return line;
            }
        });
        list.setOnItemClickListener((p,v,n,id)->{Saved file=j.saved.get(n);play(file.uri,file.name);});
        u.add(box,list,MATCH,Math.min(252,Math.max(84,count*77)));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("已导出 "+count+" 个文件").setView(box)
            .setPositiveButton("完成",null).setNeutralButton("选择下一条",(dd,w)->pick()).create();
        dialog.setOnDismissListener(view->{if(current==j)current=null;});dialog.show();
    }
    void closePlayer(){
        Dialog d=playDialog;playDialog=null;
        if(d!=null&&d.isShowing())d.dismiss();
        MediaPlayer mp=player;player=null;
        if(mp!=null)mp.release();
    }
    void play(Uri uri,String title){
        closePlayer();
        LinearLayout box=dialogBox();TextView timeDisplay=u.txt("正在加载…",14,MUTED,false);
        SeekBar seek=new SeekBar(this);seek.setEnabled(false);
        TextView control=u.action("播放",WHITE,ACCENT);control.setEnabled(false);
        box.addView(timeDisplay);u.gap(box,10);u.add(box,seek,MATCH,40);u.gap(box,12);u.add(box,control,MATCH,47);
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(box).setPositiveButton("关闭",null).create();
        d.setOnDismissListener(ignored->{if(playDialog==d){playDialog=null;closePlayer();}});
        playDialog=d;d.show();
        MediaPlayer mp=player=new MediaPlayer();
        mp.setOnErrorListener((p,what,extra)->{
            if(player==p){control.setEnabled(false);seek.setEnabled(false);timeDisplay.setText("系统播放器无法试听此格式。");}
            return true;
        });
        mp.setOnCompletionListener(p->{if(player==p){control.setText("重新播放");}});
        mp.setOnPreparedListener(p->{
            if(player!=p)return;
            int length=Math.max(1,p.getDuration());seek.setMax(length);seek.setEnabled(true);
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar s,int pos,boolean human){if(human&&player==p)p.seekTo(pos);}
                public void onStartTrackingTouch(SeekBar s){}
                public void onStopTrackingTouch(SeekBar s){}
            });
            control.setEnabled(true);control.setText("暂停");
            control.setOnClickListener(v->{
                if(player!=p)return;
                if(p.isPlaying()){p.pause();control.setText("播放");}else{p.start();control.setText("暂停");}
            });
            p.start();
            handler.post(new Runnable(){
                @Override public void run(){
                    if(player!=p || !control.isEnabled())return;
                    try{
                        int t=p.getCurrentPosition();
                        if(!seek.isPressed())seek.setProgress(t);
                        timeDisplay.setText(time(t)+"  /  "+time(length));
                        handler.postDelayed(this,240);
                    }catch(IllegalStateException ignored){}
                }
            });
        });
        try{mp.setDataSource(this,uri);mp.prepareAsync();}
        catch(Exception e){closePlayer();info("无法试听","请检查文件授权，或使用支持此格式的播放器。");}
    }
    void about(){
        String msg="录音轻压  1.0\n\n录音仅在手机上处理。选择录音和一个可写的文件夹后点击导出，目录会自动记住。\n\n若系统不允许选择“下载”根目录，请在里面新建一个文件夹。\n\n音频引擎使用 FFmpeg、LAME 和 Opus。";
        new AlertDialog.Builder(this).setTitle("关于").setMessage(msg).setPositiveButton("关闭",null)
            .setNeutralButton("开源许可",(d,w)->{
                try(BufferedReader in=new BufferedReader(new InputStreamReader(getAssets().open("licenses.txt"),"UTF-8"))){
                    StringBuilder b=new StringBuilder();String line;while((line=in.readLine())!=null)b.append(line).append('\n');
                    info("开源许可",b.toString());
                }catch(Exception e){info("提示","无法打开许可文件");}
            }).show();
    }
}
