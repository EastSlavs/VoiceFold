package cn.voicefold.app;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import java.util.Locale;
import java.io.*;
import java.util.*;

final class AudioFiles {
    static final String[] FORMATS={"M4A","MP3","Opus","FLAC"};
    static final String[] EXT={"m4a","mp3","opus","flac"};
    static final String[] MIME={"audio/mp4","audio/mpeg","audio/ogg","audio/flac"};
    static final String[] LABELS={"M4A · AAC","MP3","Opus","FLAC"};
    static String name(ContentResolver cr,Uri uri) {
        try(Cursor c=cr.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null && c.moveToFirst()&&!c.isNull(0))return c.getString(0);
        }catch(Exception ignored){}
        return "录音";
    }
    static String stem(String name) {
        int dot=name.lastIndexOf('.');
        String s=(dot>0?name.substring(0,dot):name).replaceAll("[\\x00-\\x1f\\\\/:*?\"<>|]","_").trim();
        if(s.isEmpty()||s.equals(".")||s.equals(".."))s="录音";
        return s.codePointCount(0,s.length())>46?s.substring(0,s.offsetByCodePoints(0,46)):s;
    }
    static String size(long bytes) {
        if(bytes<1000000)return String.format(Locale.US,"%.1f KB",bytes/1000.);
        if(bytes<1000000000)return String.format(Locale.US,"%.1f MB",bytes/1000000.);
        return String.format(Locale.US,"%.2f GB",bytes/1000000000.);
    }
    static String time(long ms) {
        long s=Math.max(0,ms/1000);
        if(s<3600)return String.format(Locale.US,"%02d:%02d",s/60,s%60);
        return String.format(Locale.US,"%d:%02d:%02d",s/3600,s/60%60,s%60);
    }
    static String folder(Uri tree) {
        try {
            String id=DocumentsContract.getTreeDocumentId(tree);
            if("com.android.externalstorage.documents".equals(tree.getAuthority())){
                return id.replaceFirst("^primary:","内部存储 / ").replace("/"," / ").replaceAll(" +"," ");
            }
            return id;
        }catch(Exception e){return "已选择目录";}
    }
    static Uri parent(Uri tree) {
        return DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
    }
    static String reason(Throwable e){
        if(e instanceof SecurityException)return "文件授权已失效，请重新选择录音和导出目录。";
        if(e instanceof FileNotFoundException)return "无法访问文件或目录，请重新选择。";
        if(e instanceof LinkageError)return "无法加载音频模块，请确认安装包适用于这台手机。";
        String s=e.getMessage();
        if(s!=null && s.contains("ENOSPC"))return "手机空间不足，请清理空间后重试。";
        return s==null?"处理失败，请检查文件和剩余空间。":s;
    }
    static void erase(File f){
        if(f.isDirectory()){
            File[] all=f.listFiles();
            if(all!=null)for(File part:all)erase(part);
        }
        f.delete();
    }
    static final class Saved {
        final Uri uri; final String name; final long bytes;
        Saved(Uri u,String n,long b){uri=u;name=n;bytes=b;}
    }
}
