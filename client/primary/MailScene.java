package com.github.biphqq3j.gara_hisoka;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;

// A single postcard and a small, independent activity indicator. No account data.
final class MailScene extends LinearLayout {
    enum Kind {
        RECEIVE("scene_receive","木の私書箱から手紙を取り出す書生と、見守る郵便局員"),
        SEND("scene_send","桜の下で丸いポストに手紙を投函する書生と郵便局員"),
        COUNTER("scene_counter","窓口で台帳を確認する郵便局員と待っている書生");
        final String resource,description;
        Kind(String resource,String description){this.resource=resource;this.description=description;}
    }
    final Kind kind;
    private final Runnable reveal=this::showPicture;

    MailScene(Context context,Kind kind){
        super(context);
        this.kind=kind;
        setOrientation(VERTICAL);
        setVisibility(GONE);
        setFocusable(false);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}

    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        // Very short lookups should finish without flashing an illustration.
        if(kind==Kind.COUNTER)postDelayed(reveal,400);
        else showPicture();
    }
    private void showPicture(){
        if(!isAttachedToWindow() || getChildCount()!=0)return;
        try{
            int id=getResources().getIdentifier(kind.resource,"drawable",getContext().getPackageName());
            if(id==0)return;
            BitmapFactory.Options options=new BitmapFactory.Options();
            options.inPreferredConfig=Bitmap.Config.RGB_565;
            options.inScaled=false;
            Bitmap bitmap=BitmapFactory.decodeResource(getResources(),id,options);
            if(bitmap==null)return;

            ImageView picture=new ImageView(getContext());
            picture.setContentDescription(kind.description);
            picture.setAdjustViewBounds(true);
            picture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            picture.setImageBitmap(bitmap);
            GradientDrawable mount=new GradientDrawable();
            mount.setColor(0xfffffcf0);
            mount.setStroke(dp(1),0xffbaaa86);
            mount.setCornerRadius(dp(3));
            picture.setBackground(mount);
            int rim=dp(6);
            picture.setPadding(rim,rim,rim,rim);
            LayoutParams lp=new LayoutParams(-1,-2);
            lp.topMargin=dp(12);
            addView(picture,lp);
            addView(new Letter(getContext(),kind),new LayoutParams(-1,dp(48)));
            setVisibility(VISIBLE);
        }catch(Resources.NotFoundException | OutOfMemoryError ignored){
            // A failed illustration must never prevent cancellation or send a second request.
            removeAllViews();
        }
    }
    @Override protected void onDetachedFromWindow(){
        removeCallbacks(reveal);
        super.onDetachedFromWindow();
    }

    // A repeating sealed letter, independent of delivery or download progress.
    private static final class Letter extends View {
        private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Kind kind;
        private final Runnable tick=this::invalidate;
        private final float unit;
        private long started;
        Letter(Context context,Kind kind){
            super(context);
            this.kind=kind;
            unit=getResources().getDisplayMetrics().density;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            started=SystemClock.uptimeMillis();
        }
        @Override protected void onDetachedFromWindow(){
            removeCallbacks(tick);
            super.onDetachedFromWindow();
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float t=((SystemClock.uptimeMillis()-started)%3200)/3200f;
            float width=getWidth()/unit, span=width*.35f;
            float x=kind==Kind.COUNTER?0:(kind==Kind.SEND?1:-1)*(2*t-1)*span;
            float wave=(float)Math.sin(t*2*Math.PI);
            canvas.save();
            canvas.scale(unit,unit);
            canvas.translate(width/2,getHeight()/(2*unit));
            ink.setColor(0xffac9d7a);
            for(int i=-10;i<=10;i++)canvas.drawCircle(span*i/10,0,1.25f,ink);
            canvas.translate(x,wave*2);
            canvas.rotate(6*wave);
            if(kind!=Kind.COUNTER){
                float scale=Math.min(1f,Math.min(t,1-t)*10);
                canvas.scale(scale,scale);
            }
            ink.setColor(0xff17394a);
            canvas.drawRoundRect(-15,-10,15,10,2,2,ink);
            ink.setColor(0xfffff8de);
            canvas.drawRect(-13,-8,13,8,ink);
            ink.setStrokeWidth(1.5f);
            ink.setColor(0xffb88451);
            canvas.drawLine(-13,8,-4,0,ink);
            canvas.drawLine(13,8,4,0,ink);
            ink.setColor(0xff17394a);
            canvas.drawLine(-13,-8,0,2,ink);
            canvas.drawLine(13,-8,0,2,ink);
            ink.setColor(0xffc83b29);
            canvas.drawCircle(0,2,3.4f,ink);
            canvas.restore();
            removeCallbacks(tick);
            if(isShown() && getWindowVisibility()==VISIBLE)postDelayed(tick,100);
        }
    }
}
