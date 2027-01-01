package com.github.biphqq3j.gara_hisoka;

import android.graphics.ImageFormat;
import android.hardware.Camera;
import android.os.Handler;
import android.view.Gravity;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@SuppressWarnings("deprecation")
final class Scanner implements SurfaceHolder.Callback {
    interface Listener { void done(String value); }
    private static native String decode(byte[] frame,int width,int height);
    private static native String validate(String text);
    private final Handler ui=new Handler();
    private final SurfaceView preview;
    private final SurfaceHolder holder;
    private final Listener listener;
    private final boolean safety;
    private Camera camera;
    private volatile boolean closed;
    private boolean continuous,autofocus;
    private int width,height;
    private long nextFocus;

    Scanner(SurfaceView preview,boolean safety,Listener listener){
        this.safety=safety;
        this.preview=preview;
        this.listener=listener;
        holder=preview.getHolder();
        holder.addCallback(this);
        ui.postDelayed(()->finish(null),60000);
    }
    static int[] fit(int w,int h,int angle,int availableWidth,int availableHeight){
        int x=angle%180==0?w:h,y=angle%180==0?h:w;
        float scale=Math.min((float)availableWidth/x,(float)availableHeight/y);
        return new int[]{Math.round(x*scale),Math.round(y*scale)};
    }
    @Override public void surfaceCreated(SurfaceHolder surface){
        if(closed)return;
        try {
            Camera.CameraInfo info=new Camera.CameraInfo();
            int index=0;
            while(index<Camera.getNumberOfCameras()){
                Camera.getCameraInfo(index,info);
                if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK)break;
                index++;
            }
            camera=Camera.open(index);
            Camera.Parameters params=camera.getParameters();
            Camera.Size best=null;
            int score=Integer.MAX_VALUE;
            for(Camera.Size size:params.getSupportedPreviewSizes()){
                if(size.width>1280 || size.height>1280)continue;
                int d=Math.abs(size.width-960)+Math.abs(size.height-720)*2;
                if(d<score){best=size;score=d;}
            }
            if(best==null){finish(null);return;}
            params.setPreviewSize(best.width,best.height);
            params.setPreviewFormat(ImageFormat.NV21);
            List<String> modes=params.getSupportedFocusModes();
            if(modes!=null){
                if(modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                else if(modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO))
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
                else if(modes.contains(Camera.Parameters.FOCUS_MODE_AUTO))
                    params.setFocusMode(Camera.Parameters.FOCUS_MODE_AUTO);
            }
            camera.setParameters(params);
            params=camera.getParameters();
            continuous=Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE.equals(params.getFocusMode()) ||
                Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO.equals(params.getFocusMode());
            autofocus=Camera.Parameters.FOCUS_MODE_AUTO.equals(params.getFocusMode());
            width=params.getPreviewSize().width;
            height=params.getPreviewSize().height;
            int angle=(info.orientation-preview.getDisplay().getRotation()*90+360)%360;
            FrameLayout container=(FrameLayout)preview.getParent();
            int[] size=fit(width,height,angle,container.getWidth(),container.getHeight());
            preview.setLayoutParams(new FrameLayout.LayoutParams(size[0],size[1],Gravity.CENTER));
            camera.setDisplayOrientation(angle);
            camera.setPreviewDisplay(surface);
            camera.startPreview();
            next();
        }catch(Exception e){finish(null);}
    }
    @Override public void surfaceChanged(SurfaceHolder s,int format,int w,int h){}
    @Override public void surfaceDestroyed(SurfaceHolder s){close();}
    void refocus(){
        if(closed || camera==null || !(autofocus || continuous))return;
        nextFocus=android.os.SystemClock.elapsedRealtime()+2500;
        try{
            camera.cancelAutoFocus();
            camera.autoFocus((success,c)->{
                if(continuous && !closed)ui.postDelayed(()->{
                    if(!closed)try{camera.cancelAutoFocus();}catch(RuntimeException ignored){}
                },750);
            });
        }catch(RuntimeException ignored){}
    }
    static String readFrame(byte[] frame,int width,int height){
        if(width<80 || height<80 || width>1280 || height>1280 || frame.length<width*height)return null;
        String text=readCentre(frame,width,height);
        return text!=null?text:decode(frame,width,height);
    }
    static String readCentre(byte[] frame,int width,int height){
        return readCentre(frame,width,height,false);
    }
    static String readCentre(byte[] frame,int width,int height,boolean safety){
        if(width<80 || height<80 || width>1280 || height>1280 || frame.length<width*height)return null;
        // Decode luminance at camera resolution, independent of the scaled preview.
        int side=Math.min(width,height);
        try{
            PlanarYUVLuminanceSource centre=new PlanarYUVLuminanceSource(frame,width,height,
                (width-side)/2,(height-side)/2,side,side,false);
            for(int i=0;i<4;i++){
                if(i==2){
                    // A finder pattern near the bottom can be missed on the first pass.
                    byte[] rotated=new byte[side*side];
                    for(int y=0;y<side;y++){
                        int src=(y+(height-side)/2)*width+(width-side)/2;
                        for(int x=0;x<side;x++)rotated[x*side+side-1-y]=frame[src+x];
                    }
                    centre=new PlanarYUVLuminanceSource(rotated,side,side,0,0,side,side,false);
                }
                try{
                    LuminanceSource source=i%2==0?centre:centre.invert();
                    Result result=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source)),
                        Collections.singletonMap(DecodeHintType.TRY_HARDER,Boolean.TRUE));
                    if(safety){
                        // A safety number is binary protobuf, never a provisioning URL.
                        if(result.getResultMetadata()==null)return "";
                        Object bytes=result.getResultMetadata().get(ResultMetadataType.BYTE_SEGMENTS);
                        if(!(bytes instanceof List))return "";
                        List<?> segments=(List<?>)bytes;
                        if(segments.size()!=1 || !(segments.get(0) instanceof byte[]))return "";
                        byte[] raw=(byte[])segments.get(0);
                        if(raw.length==0 || raw.length>512)return "";
                        return android.util.Base64.encodeToString(raw,android.util.Base64.NO_WRAP);
                    }
                    String text=result.getText();
                    if(text==null || text.length()>4096)return "";
                    String url=validate(text);
                    return url==null?"":url;
                }catch(ReaderException ignored){}
            }
        }catch(LinkageError | RuntimeException ignored){}
        return null;
    }
    private void next(){
        if(closed || camera==null)return;
        if(autofocus && android.os.SystemClock.elapsedRealtime()>=nextFocus)refocus();
        try {
            camera.setOneShotPreviewCallback((frame,c)->{
                if(closed)return;
                if(frame==null){ui.postDelayed(this::next,180);return;}
                new Thread(null,()->{
                    String value;
                    try{value=closed?null:safety?readCentre(frame,width,height,true):readFrame(frame,width,height);}
                    catch(LinkageError | RuntimeException | OutOfMemoryError e){ui.post(()->finish(null));return;}
                    finally{Arrays.fill(frame,(byte)0);}
                    if(closed)return;
                    if(value!=null)ui.post(()->finish(value));
                    else ui.postDelayed(this::next,120);
                },"qr",3*1024*1024).start();
            });
        }catch(RuntimeException e){finish(null);}
    }
    private void finish(String qr){
        if(closed)return;
        close();
        listener.done(qr);
    }
    void close(){
        if(closed)return;
        closed=true;
        ui.removeCallbacksAndMessages(null);
        holder.removeCallback(this);
        if(camera!=null){
            try{camera.setPreviewCallback(null);camera.stopPreview();}catch(RuntimeException ignored){}
            camera.release();
            camera=null;
        }
    }
}
