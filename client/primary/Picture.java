package com.github.biphqq3j.gara_hisoka;

import android.content.ContentResolver;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.CancellationSignal;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

// Keep the original file unchanged. Only the on-screen bitmap is downsampled.
final class Picture {
    static final int LIMIT=8*1024*1024;
    final byte[] bytes;
    final String mime;
    final int width,height;
    final Bitmap preview;

    private Picture(byte[] data,BitmapFactory.Options bounds,Bitmap bitmap){
        bytes=data;
        width=bounds.outWidth;
        height=bounds.outHeight;
        mime=bounds.outMimeType;
        preview=bitmap;
    }
    String title(){
        return mime.substring(6).toUpperCase(java.util.Locale.US)+"　"+width+"×"+height+
            "　"+((bytes.length+1023)/1024)+" KiB";
    }
    String filename(){
        return "hisoka-"+System.currentTimeMillis()+"."+("image/jpeg".equals(mime)?"jpg":mime.substring(6));
    }
    // Convert only when a square profile image or a compact copy was requested.
    Picture jpeg(boolean square) throws IOException {
        int w=preview.getWidth(),h=preview.getHeight();
        int side=Math.min(w,h);
        Bitmap src=preview;
        if(square)src=Bitmap.createBitmap(preview,(w-side)/2,(h-side)/2,side,side);
        int bound=square?512:960;
        float scale=Math.min(1f,(float)bound/Math.max(src.getWidth(),src.getHeight()));
        Bitmap thumb=Bitmap.createScaledBitmap(src,Math.max(1,Math.round(src.getWidth()*scale)),
                Math.max(1,Math.round(src.getHeight()*scale)),true);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        if(!thumb.compress(Bitmap.CompressFormat.JPEG,square?88:82,out))throw new IOException();
        return decode(out.toByteArray());
    }
    static Picture decode(byte[] bytes) throws IOException {
        if(bytes==null || bytes.length==0 || bytes.length>LIMIT)throw new IOException();
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
        int w=bounds.outWidth,h=bounds.outHeight;
        if(w<=0 || h<=0 || w>16384 || h>16384 || (long)w*h>48000000 ||
            !("image/jpeg".equals(bounds.outMimeType) || "image/png".equals(bounds.outMimeType)
            || "image/webp".equals(bounds.outMimeType) || "image/gif".equals(bounds.outMimeType)))
            throw new IOException();
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inSampleSize=1;
        while(Math.max(w,h)>1024*options.inSampleSize)options.inSampleSize*=2;
        options.inScaled=false;
        Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        if(bitmap==null)throw new IOException();
        return new Picture(bytes,bounds,bitmap);
    }
    static byte[] read(InputStream in,long length,CancellationSignal signal) throws IOException {
        if(length>LIMIT)throw new IOException();
        ByteArrayOutputStream out=new ByteArrayOutputStream(length>0?(int)length:16384);
        byte[] buffer=new byte[16384];
        int n;
        while(true){
            signal.throwIfCanceled();
            n=in.read(buffer);
            if(n<0)break;
            if(n==0 || n>LIMIT-out.size())throw new IOException();
            out.write(buffer,0,n);
        }
        if(out.size()==0 || (length>=0 && length!=out.size()))throw new IOException();
        return out.toByteArray();
    }
    static Picture open(ContentResolver resolver,Uri uri,CancellationSignal signal) throws IOException {
        if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))throw new IOException();
        byte[] data;
        try(AssetFileDescriptor fd=resolver.openAssetFileDescriptor(uri,"r",signal)){
            if(fd==null)throw new IOException();
            try(InputStream in=fd.createInputStream()){
                data=read(in,fd.getLength(),signal);
            }
        }
        signal.throwIfCanceled();
        return decode(data);
    }
    void write(OutputStream out,CancellationSignal signal) throws IOException {
        for(int pos=0;pos<bytes.length;pos+=16384){
            signal.throwIfCanceled();
            out.write(bytes,pos,Math.min(bytes.length-pos,16384));
        }
        out.flush();
    }
    void export(ContentResolver resolver,Uri uri,CancellationSignal signal) throws IOException {
        if(!ContentResolver.SCHEME_CONTENT.equals(uri.getScheme()))throw new IOException();
        try(AssetFileDescriptor fd=resolver.openAssetFileDescriptor(uri,"wt",signal)){
            if(fd==null)throw new IOException();
            try(OutputStream out=fd.createOutputStream()){
                write(out,signal);
            }
        }
    }
}
