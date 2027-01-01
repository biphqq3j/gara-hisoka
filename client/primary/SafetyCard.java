package com.github.biphqq3j.gara_hisoka;

import android.graphics.Bitmap;
import android.util.Base64;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.nio.charset.StandardCharsets;

final class SafetyCard {
    final String address,digits,qr;
    final int state;
    SafetyCard(String id,String number,String payload,int mark){
        address=id;digits=number;qr=payload;state=mark;
    }
    String formatted(){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<60;i+=5){
            if(i>0)out.append(i%15==0?'\n':' ');
            out.append(digits,i,i+5);
        }
        return out.toString();
    }
    Bitmap render(int pixels) throws WriterException {
        // ZXing defaults to ISO-8859-1 in QR byte mode. Preserve every protobuf byte.
        byte[] raw=Base64.decode(qr,Base64.NO_WRAP);
        String binary=new String(raw,StandardCharsets.ISO_8859_1);
        BitMatrix code=new QRCodeWriter().encode(binary,BarcodeFormat.QR_CODE,pixels,pixels);
        int side=code.getWidth();
        Bitmap image=Bitmap.createBitmap(side,side,Bitmap.Config.RGB_565);
        int[] row=new int[side];
        for(int y=0;y<side;y++){
            for(int x=0;x<side;x++)row[x]=code.get(x,y)?0xff000000:0xffffffff;
            image.setPixels(row,0,side,0,y,side,1);
        }
        return image;
    }
}
