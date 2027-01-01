package com.github.biphqq3j.gara_hisoka;

import android.app.*;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.content.*;
import android.graphics.*;
import android.os.Bundle;
import android.text.InputType;
import android.net.Uri;
import android.text.InputFilter;
import android.view.inputmethod.EditorInfo;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.security.SecureRandom;
import java.util.*;
import java.util.concurrent.atomic.*;

public final class Manual extends Activity {
    private static final AtomicLong sequence=new AtomicLong(0);
    private static final AtomicBoolean running=new AtomicBoolean();
    native int perform(long id,int op,String path,String key,String peer,long ts,String body,String draft,byte[] image,int width,int height);
    native void cancel(long id);
    private long current,interruptedSend;
    private boolean active, loaded, atHome, uncertain;
    private int operation;
    private static final int RECEIVE=2, OPEN=3, SEND=4, CHECK=5, SMS=6, CONFIRM=7, ABANDON=8;
    private static final int SYNC=12, BOOK=13, PHONE=14, NEW=15, LINK=16, DEVICES=17, USERNAME=18, SENT=19;
    private static final int IN_IMAGE=22,OUT_IMAGE=23,FILE_IO=30,OPEN_FILE=41,SAVE_FILE=42;
    private static final int PEOPLE=28,SEAL=29,MARK=31,UNMARK=32,COMPARE=33,CSV=34,SAVE_CSV=43;
    private boolean registered, inMenu, started, uncertainLink;
    private boolean choosingKey;
    private Runnable menuSource;
    private final MenuKey menuPress=new MenuKey();
    private Scanner scanner;
    private Runnable expiry;
    private android.os.CancellationSignal query;
    private final List<String> devices=new ArrayList<>();
    private String challengeNumber;
    private boolean awaitingBrowser, waitingSms, unknownRegistration;
    private SharedPreferences prefs;
    private LinearLayout page;
    private ScrollView scroll;
    private TextView status;
    private EditText edit;
    private final List<View> controls=new ArrayList<>();
    private final List<Row> rows=new ArrayList<>();
    private static final class Row {
        final String peer,name,body;
        final long ts;
        final int[] images;
        Row(String p,long t,String n,String b){this(p,t,n,b,new int[0]);}
        Row(String p,long t,String n,String b,int[] sizes){peer=p;ts=t;name=n;body=b;images=sizes;}
        String recipient(){
            String n=name.isEmpty()?"":name+"\n";
            String number=ts==0 && !body.isEmpty()?body+"  ":"";
            return n+number+"["+peer.substring(0,Math.min(12,peer.length()))+"]";
        }
        String title(){
            return (name.isEmpty()?"名前未確認":name)+"  ["+peer.substring(0,8)+"]  "+android.text.format.DateFormat.format("MM/dd HH:mm",ts);
        }
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String s){
        TextView v=new TextView(this);
        v.setTextSize(16);
        v.setTextColor(0xff123747);
        v.setText(s);
        v.setPadding(dp(4),dp(5),dp(4),dp(5));
        page.addView(v);
        return v;
    }
    // Keep only a currently visible, bounded task awake. Do not alter OS power settings.
    private final Runnable releaseDisplay=()->getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    private void updateDisplay(){
        page.removeCallbacks(releaseDisplay);
        if(active && (current!=0 || scanner!=null)){
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            // Backstop for stalled external file providers. Network operations time out by 180 s.
            page.postDelayed(releaseDisplay,210000);
        }else releaseDisplay.run();
    }
    private void setCurrent(long id){
        current=id;
        updateDisplay();
    }
    private void reset(String s){
        if(scanner!=null){scanner.close();scanner=null;updateDisplay();}
        if(expiry!=null){page.removeCallbacks(expiry);expiry=null;}
        viewBack=null;
        choosingKey=false;
        menuSource=null;
        menuPress.reset();
        inMenu=false;
        atHome=false;
        page.removeAllViews();
        scroll.scrollTo(0,0);
        controls.clear();
        edit=null;
        status=label(s);
        status.setTextSize(17);
        status.setTextColor(Color.WHITE);
        status.setBackgroundColor(0xff123747);
        status.setPadding(dp(9),dp(9),dp(9),dp(9));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private void control(TextView v){
        v.setId(View.generateViewId());
        v.setSaveEnabled(false);
        v.setTextColor(0xff132d39);
        paper(v,false);
        v.setOnFocusChangeListener(this::paper);
        v.setPadding(dp(8),dp(8),dp(8),dp(8));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.setMargins(0,dp(3),0,dp(3));
        if(!controls.isEmpty()){
            View prev=controls.get(controls.size()-1);
            prev.setNextFocusDownId(v.getId());
            v.setNextFocusUpId(prev.getId());
        }
        controls.add(v);
        page.addView(v,lp);
        if(controls.size()==1)v.requestFocus();
    }
    private void button(String s,View.OnClickListener click){
        Button b=new Button(this);
        b.setText(s); b.setAllCaps(false);
        b.setOnClickListener(click);
        control(b);
    }
    private void home(String title){
        reset(title);
        atHome=true;
        if(!loaded)return;
        button("端末の保存・登録状態を確認",v->start(CHECK,null,"",""));
        label("試作版です。登録すると今のメイン端末が使えなくなります。履歴は移りません。");
        button("このアプリについて",v->about(()->home(title)));
    }
    private void about(Runnable back){
        reset("ひそか　1.5");
        viewBack=back;
        label("Signal® サービス用の非公式アプリです。Signal の認証・公認を受けていません。利用規約への適合を含め、利用はすべて自己責任です。");
        label("© 2026–2027 biphqq3j and contributors\nAGPL-3.0-only　無保証\nこの条件で改変・再配布できます。");
        label("ソースコード\nhttps://github.com/biphqq3j/gara-hisoka").setTextSize(14);
        Runnable here=()->about(back);
        button("戻る",v->back.run());
        button("作者・変更点と商標",v->readNotice("NOTICE",here));
        button("ライセンス全文",v->readNotice("LICENSE",here));
        try{
            for(String file:getAssets().list("LICENSES"))
                button(file,v->readNotice("LICENSES/"+file,here));
        }catch(java.io.IOException e){label("ライセンス一覧を読み込めません。");}
    }
    private void readNotice(String file,Runnable back){
        reset(file);
        viewBack=back;
        button("戻る",v->back.run());
        try(java.io.BufferedReader input=new java.io.BufferedReader(
                new java.io.InputStreamReader(getAssets().open(file),"UTF-8"))){
            StringBuilder part=new StringBuilder();
            for(String line;(line=input.readLine())!=null;){
                part.append(line).append('\n');
                if(part.length()>=800){
                    label(part.toString()).setTextSize(14);
                    part.setLength(0);
                }
            }
            if(part.length()>0)label(part.toString()).setTextSize(14);
        }catch(java.io.IOException e){label("文書を読み込めません。");}
        button("戻る",v->back.run());
    }
    private void ready(String title){
        reset(title);
        rows.clear();
        devices.clear();
        dashboard();
    }
    private android.graphics.drawable.Drawable icon(String name,int size){
        int id=getResources().getIdentifier(name,"drawable",getPackageName());
        android.graphics.drawable.Drawable d=getDrawable(id);
        d.setBounds(0,0,dp(size),dp(size));
        return d;
    }
    private void post(String image,String name,View.OnClickListener click){
        Button b=new Button(this);
        b.setAllCaps(false);
        b.setText(name);
        b.setTextSize(inMenu?16:17);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        b.setCompoundDrawables(icon("post_"+image,inMenu?30:38),null,null,null);
        b.setCompoundDrawablePadding(dp(inMenu?12:15));
        b.setOnClickListener(click);
        control(b);
        if(inMenu){
            b.setPadding(dp(12),dp(3),dp(8),dp(3));
            b.setMinHeight(dp(40));
            b.setMinimumHeight(dp(40));
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)b.getLayoutParams();
            lp.setMargins(0,dp(1),0,dp(1));
            b.setLayoutParams(lp);
        }else{
            b.setPadding(dp(14),dp(6),dp(10),dp(6));
            b.setMinHeight(dp(54));
        }
    }
    private void paper(View view,boolean focused){
        android.graphics.drawable.GradientDrawable sheet=new android.graphics.drawable.GradientDrawable();
        sheet.setCornerRadius(dp(5));
        sheet.setColor(focused?0xffffde89:0xfffffdf6);
        sheet.setStroke(dp(focused?2:1),focused?0xffa44525:0xffd8ccb7);
        view.setBackground(sheet);
    }
    private void dashboard(){
        registered=true;
        atHome=true;
        String note=status.getText().toString();
        menuSource=()->{reset(note);dashboard();};
        status.setText("ひそか");
        status.setTextSize(22);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setCompoundDrawables(icon("hikyaku",37),null,null,null);
        status.setCompoundDrawablePadding(dp(12));
        status.setPadding(dp(10),dp(6),dp(8),dp(6));
        page.addView(new View(this){
            @Override protected void onDraw(Canvas c){
                Paint stripe=new Paint(Paint.ANTI_ALIAS_FLAG);
                stripe.setStrokeWidth(dp(10));
                for(int x=0;x<getWidth()+dp(24);x+=dp(36)){
                    stripe.setColor(0xffca4832);c.drawLine(x,dp(9),x+dp(12),-dp(5),stripe);
                    stripe.setColor(0xff356471);c.drawLine(x+dp(18),dp(9),x+dp(30),-dp(5),stripe);
                }
            }
        },new LinearLayout.LayoutParams(-1,dp(5)));
        if(!note.equals("ひそか"))label(note).setTextSize(14);
        post("box","新着を手動受信",v->start(RECEIVE,null,"",""));
        post("folder","受信箱",v->start(OPEN,null,"",""));
        post("pen","新規メッセージ",v->choose());
        post("sent","送信済み",v->start(SENT,null,"",""));
        post("stamp","プロフィール",v->openProfile());
        post("book","メニュー",v->menu());
        label(menuKey()==MenuKey.DEFAULT?"十字キー左上の電話帳キーでメニュー":"メニューキーで電話帳・端末のリンク").setTextSize(13);
        button("このアプリについて",v->about(()->{reset(note);dashboard();}));
    }
    private static final int PROFILE=25, SAVE_PROFILE=26;
    private String profileData;
    private void profile(long id,String values){
        runOnUiThread(()->{if(active && current==id)profileData=values;});
    }
    private void openProfile(){
        start(PROFILE,null,"","");
    }
    private static final class Card{
        String given,family,about,emoji,action="keep";
        boolean hasImage;
        Picture image;
        Card(String g,String f,String a,String e,boolean has,Picture file){
            given=g;family=f;about=a;emoji=e;hasImage=has;image=file;
        }
        String json(){
            return new org.json.JSONArray().put(given).put(family).put(about).put(emoji).put(action).toString();
        }
    }
    private void finishProfile(int op,int result,Picture avatar){
        String json=profileData;
        profileData=null;
        if(result<0 || json==null){
            ready(result==-70?"入力内容を確認してください":op==PROFILE?"プロフィールを取得できません。通信状態を確認してください。":
                "更新結果を確認できません。プロフィールを開き直してください。");
            return;
        }
        try{
            org.json.JSONArray v=new org.json.JSONArray(json);
            editProfile(new Card(v.getString(0),v.getString(1),v.getString(2),v.getString(3),
                "yes".equals(v.getString(4)),avatar),op==PROFILE?"自分のプロフィール":"プロフィールを更新しました");
        }catch(org.json.JSONException e){ready("プロフィールを開き直してください");}
    }
    private EditText field(String title,String value){
        EditText input=new EditText(this);
        input.setHint(title);
        input.setContentDescription(title);
        input.setText(value);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setOnEditorActionListener((v,a,e)->true);
        control(input);
        return input;
    }
    private int bytes(String s){return s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;}
    private void editProfile(Card card,String title){
        reset(title);
        label("名（必須）・姓・自己紹介・絵文字");
        EditText g=field("名 またはニックネーム",card.given);
        EditText f=field("姓",card.family);
        EditText a=field("自己紹介",card.about);
        EditText e=field("絵文字",card.emoji);
        Runnable read=()->{
            card.given=g.getText().toString().trim();card.family=f.getText().toString().trim();
            card.about=a.getText().toString().trim();card.emoji=e.getText().toString().trim();
        };
        if(card.image!=null)showPicture(card.image,86);
        else if(card.hasImage)label("写真あり（プレビューを取得できません）");
        if(card.action.equals("remove"))label("保存すると写真を削除します。");
        button(card.hasImage?"写真を変更":"写真を追加",v->{
            read.run();
            chooseFile(null,(file,error)->{
                if(file!=null){
                    card.image=file;card.hasImage=true;card.action="replace";
                }
                editProfile(card,error==null?"自分のプロフィール":error);
            },true);
        });
        if(card.hasImage)button("写真を削除",v->{
            read.run();card.action="remove";card.image=null;card.hasImage=false;
            editProfile(card,"写真を削除予定");
        });
        button("変更内容を確認",v->{
            read.run();
            if(card.given.isEmpty()){g.setError("名を入力してください");g.requestFocus();return;}
            if(bytes(card.given)+bytes(card.family)+(card.family.isEmpty()?0:1)>257){
                g.setError("名前を短くしてください");g.requestFocus();return;
            }
            if(bytes(card.about)>512){a.setError("自己紹介を短くしてください");a.requestFocus();return;}
            if(bytes(card.emoji)>32){e.setError("絵文字を短くしてください");e.requestFocus();return;}
            reset("プロフィールを保存しますか？");
            label(("名前　"+card.family+" "+card.given).trim());
            label("自己紹介　"+(card.about.isEmpty()?"なし":card.about));
            label("絵文字　"+(card.emoji.isEmpty()?"なし":card.emoji));
            if(card.image!=null)showPicture(card.image,120);
            label(card.action.equals("remove")?"写真を削除します。":card.action.equals("replace")?
                "この写真を設定します。":"写真は変更しません。");
            button("書き直す",w->editProfile(card,"自分のプロフィール"));
            button("プロフィールを保存",w->{
                start(SAVE_PROFILE,null,"",card.json(),card.action.equals("replace")?card.image:null,null);
            });
            button("取りやめる",w->stop());
        });
        label("任意の項目は空欄にして保存すると消せます。写真は中央を正方形に切り取ります。");
        button("変更を破棄して戻る",v->stop());
    }
    private void delivery(int code){
        uncertain=code<0 && !(-63<=code && code<=-50 && code!=-56) && code!=-40;
        String message;
        switch(code){
            case 0:message="送信処理完了。配達は未確認です。";break;
            case -40:message="未送信　画像の形式を確認してください";break;
            case -50:message="未送信 P50　相手または接続の準備で停止";break;
            case -51:message="未送信 P51　画像の送信準備で停止";break;
            case -52:message="未送信 P52　画像の送信先を取得できません";break;
            case -53:message="未送信 P53　画像の転送を開始できません";break;
            case -54:message="未送信 P54　画像の転送が完了しませんでした";break;
            case -55:message="未送信 P55　画像の添付情報を確認できません";break;
            case -57:message="Signal 受付済み P57　他端末への同期は未確認。再送しないでください";break;
            case -58:message="Signal 受付済み P58　履歴保存は未確認。再送しないでください";break;
            case -59:message="未送信 P59　回数制限です。しばらくお待ちください";break;
            case -60:message="未送信 P60　画像を縮小してください";break;
            case -61:message="未送信 P61　画像の送信許可を取得できません";break;
            case -62:message="未送信 P62　画像転送の時間切れです";break;
            case -63:message="未送信 P63　画像転送中に中止しました";break;
            default:message="送信結果不明 P56　自動再送しません。相手にご確認ください";
        }
        ready(message);
    }
    private void menu(){
        Runnable origin=menuSource;
        int selected=controls.indexOf(getCurrentFocus());
        reset("ひそか　メニュー");
        inMenu=true;
        viewBack=origin==null?this::stop:()->{
            origin.run();
            if(selected>=0 && selected<controls.size())controls.get(selected).requestFocus();
        };
        post("contact","連絡先から送信",v->start(BOOK,null,"",""));
        post("sync","電話帳を同期",v->confirmSync());
        post("phone","番号で探す",v->search(PHONE));
        post("search","ユーザーネームで探す",v->search(USERNAME));
        post("stamp","プロフィール",v->openProfile());
        post("seal","安全番号を確認",v->start(PEOPLE,null,"","seal"));
        post("ledger","相手別に CSV 出力",v->start(PEOPLE,null,"","csv"));
        post("link","端末をリンク",v->scan());
        post("devices","リンク済み端末",v->start(DEVICES,null,"",""));
        post("keys","メニューキーの設定",v->chooseMenuKey());
        post("back","戻る",v->onBackPressed());
    }
    private static String keyName(int code){
        return KeyEvent.keyCodeToString(code).replace("KEYCODE_","")+"（"+code+"）";
    }
    private int menuKey(){
        return prefs.getInt("menuKey",MenuKey.DEFAULT);
    }
    private void chooseMenuKey(){
        reset("メニューキーの設定");
        choosingKey=true;
        label("現在の設定　"+(menuKey()==MenuKey.DEFAULT?"電話帳キー　":"")+keyName(menuKey()));
        label("変更するには使いたい機能キーを短く押してください。");
        button("戻る",v->stop());
        button("初期設定に戻す（電話帳キー）",v->{
            prefs.edit().remove("menuKey").apply();
            ready("電話帳キーでメニューを開けます");
        });
    }
    private void showMenuKey(int code,int scan){
        reset("電話帳キーの確認");
        label(keyName(code)).setTextSize(22);
        label("スキャンコード　"+scan);
        button("このキーでメニューを開く",v->{
            prefs.edit().putInt("menuKey",code).apply();
            ready("メニューキーを "+keyName(code)+" に設定しました");
        });
        button("もう一度確認",v->chooseMenuKey());
        button("戻る",v->stop());
    }
    private void choose(){
        reset("新規メッセージ　宛先を選ぶ");
        button("連絡先",v->start(BOOK,null,"",""));
        button("番号で探す",v->search(PHONE));
        button("ユーザーネームで探す",v->search(USERNAME));
        button("電話帳を同期",v->confirmSync());
        button("戻る",v->stop());
    }
    private void confirmSync(){
        reset("電話帳を同期しますか？");
        label("電話帳の番号を Signal サービスで照合します。名前はこの端末だけに保存します。同期に成功すると前の一覧を置き換えます。");
        label("国内番号は日本として扱います。番号で検索できない相手は一覧に出ません。");
        button("中止",v->menu());
        button("読み取って照合",v->start(SYNC,null,"",""));
    }
    private String readPhonebook(android.os.CancellationSignal signal){
        org.json.JSONArray contacts=new org.json.JSONArray();
        try(android.database.Cursor c=getContentResolver().query(Phone.CONTENT_URI,
                new String[]{Phone.NUMBER,Phone.DISPLAY_NAME},null,null,null,signal)){
            if(c==null)throw new IllegalStateException();
            while(c.moveToNext()){
                signal.throwIfCanceled();
                String n=c.getString(0);
                if(n!=null && !n.trim().isEmpty()){
                    contacts.put(new org.json.JSONArray().put(n).put(c.isNull(1)?"":c.getString(1)));
                }
            }
        }
        return contacts.toString();
    }
    private void search(int op){
        boolean byNumber=op==PHONE;
        reset(byNumber?"電話番号で探す":"ユーザーネームで探す");
        label(byNumber?"日本は 0 から、海外は + と国番号から入力。":"末尾のピリオドと数字を含む正確な名前を入力。");
        EditText field=new EditText(this);
        field.setSingleLine(true);
        field.setInputType(byNumber?InputType.TYPE_CLASS_PHONE:
            InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        field.setOnEditorActionListener((v,a,e)->true);
        control(field);
        edit=field;
        button("Signal サービスで番号を照合",v->{
            String q=field.getText().toString().trim();
            if(q.isEmpty()){status.setText("入力してください");return;}
            start(op,null,"",q);
        });
        button("戻る",v->choose());
    }
    private void contacts(int offset){
        reset("連絡先　"+(offset+1)+"〜"+Math.min(offset+8,rows.size())+" / "+rows.size()+" 件");
        menuSource=()->contacts(offset);
        for(int i=offset;i<Math.min(offset+8,rows.size());i++){
            Row r=rows.get(i);
            button(r.recipient(),v->compose(r,NEW,"",()->contacts(offset)));
        }
        if(offset+8<rows.size())button("次のページ",v->contacts(offset+8));
        if(offset>0)button("前のページ",v->contacts(offset-8));
        button("宛先を選び直す",v->choose());
    }
    private void recordList(boolean csv,int offset){
        reset(csv?"相手別に CSV 出力":"安全番号を確認");
        if(!csv)sealIcon();
        viewBack=this::menu;
        if(rows.isEmpty())label("端末に保存された個別のやりとりがありません。");
        else label("相手を選択　"+(offset+1)+"〜"+Math.min(offset+8,rows.size())+" / "+rows.size()+" 件");
        for(int i=offset;i<Math.min(offset+8,rows.size());i++){
            Row r=rows.get(i);
            button(r.recipient(),v->record(r,csv,()->recordList(csv,offset)));
        }
        if(offset+8<rows.size())button("次のページ",v->recordList(csv,offset+8));
        if(offset>0)button("前のページ",v->recordList(csv,offset-8));
        button("メニューへ",v->menu());
    }
    private void record(Row r,boolean csv,Runnable back){
        if(!csv){start(SEAL,r,"","",null,back);return;}
        reset("この相手の履歴を CSV 出力");
        viewBack=back;
        if(!r.name.isEmpty())label(r.name).setTypeface(Typeface.DEFAULT_BOLD);
        if(r.ts==0 && !r.body.isEmpty())label(r.body);
        label(r.peer).setTextSize(14);
        label("保存済みの個別メッセージを古い順に出力します。画像は添付数のみです。");
        label("CSV は暗号化されません。名前・番号・本文を含みます。端末内か SD カードを選んでください。").setTextColor(0xff983518);
        button("戻る",v->back.run());
        button("CSV の保存先を選ぶ",v->chooseCsv(r,back));
    }
    private void sealIcon(){
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setCompoundDrawables(icon("post_seal",38),null,null,null);
        status.setCompoundDrawablePadding(dp(10));
    }
    private final ThreadLocal<SafetyCard> safety=new ThreadLocal<>();
    // JNI supplies the displayed number and the exact snapshot used for confirmation.
    private void seal(String address,String digits,String qr,int state){
        safety.set(new SafetyCard(address,digits,qr,state));
    }
    SafetyCard takeSafety(){
        SafetyCard card=safety.get();
        safety.remove();
        return card;
    }
    private void notice(String title,String message,Runnable back){
        reset(title);
        viewBack=back;
        label(message);
        button("戻る",v->back.run());
    }
    private void showSeal(Row r,SafetyCard card,int op,int outcome,Runnable back){
        if(card==null || outcome!=0){
            notice("安全番号を確認できません",outcome==-71?"この相手の本人確認鍵がまだありません。個別メッセージを受信してからお試しください。":
                outcome==-72?"表示後に安全番号が変わりました。もう一度、相手と照合してください。":
                outcome==-73?"安全番号が一致しません。相手と番号を確認するまで、機密情報の送信を控えてください。":
                outcome==-74?"安全番号の QR を読み取れませんでした。相手の安全番号画面を映してください。":
                "端末内の情報を確認できませんでした。開き直してください。",back);
            sealIcon();
            return;
        }
        reset("安全番号");
        sealIcon();
        viewBack=back;
        String peer=(r.name.isEmpty()?"":r.name+"  ")+"["+card.address.substring(0,12)+"]";
        label(peer).setTypeface(Typeface.DEFAULT_BOLD);
        TextView state=label(card.state==2?"前回の確認から番号が変わりました":card.state==1?"この端末で確認済み":"未確認");
        state.setTextColor(card.state==2?0xffa22d19:card.state==1?0xff12665c:0xff69461a);
        TextView number=label(card.formatted());
        number.setTypeface(Typeface.MONOSPACE,Typeface.BOLD);
        number.setGravity(Gravity.CENTER);
        number.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,21);
        number.setBackgroundColor(0xfffffdf6);
        if(op==COMPARE)label("相手の QR と一致しました").setTextColor(0xff12665c);
        else label("相手の画面と60桁すべてを見比べるか、対面で QR を照合してください。").setTextSize(14);
        Runnable again=()->showSeal(r,card,op,0,back);
        button("自分の QR を表示",v->{
            reset("安全番号の QR");
            sealIcon();
            viewBack=again;
            label(peer);
            try{
                ImageView qr=new ImageView(this);
                qr.setContentDescription("この相手との安全番号");
                qr.setScaleType(ImageView.ScaleType.CENTER);
                int size=Math.min(dp(240),getResources().getDisplayMetrics().widthPixels-dp(24));
                qr.setImageBitmap(card.render(size));
                page.addView(qr,new LinearLayout.LayoutParams(-1,size));
                label("相手の安全番号画面で読み取ってもらってください。");
            }catch(Exception | OutOfMemoryError e){label("QR を表示できません。数字で照合してください。");}
            button("番号に戻る",w->again.run());
        });
        button("相手の QR を読み取る",v->camera(true,again,value->{
            if(value==null || value.isEmpty()){
                notice("照合できません","相手の安全番号画面の QR を、余白まで映してください。",again);
                return;
            }
            start(COMPARE,r,"",value,null,back);
        }));
        if(card.state==1){
            button("確認済みを解除",v->start(UNMARK,r,"",card.qr,null,back));
        }else{
            button("一致を確認して記録",v->{
                reset("確認済みにしますか？");
                sealIcon();
                viewBack=again;
                label(peer);
                label("60桁すべて、または相手の QR との一致を確認した場合のみ、この端末に記録します。");
                button("番号に戻る",w->again.run());
                button("一致したので記録",w->start(MARK,r,"",card.qr,null,back));
            });
        }
        button("戻る",v->back.run());
    }

    private interface CsvChoice { void done(Uri uri); }
    private CsvChoice csvChoice;
    private void chooseCsv(Row r,Runnable back){
        if(csvChoice!=null || current!=0)return;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE,"hisoka-"+android.text.format.DateFormat.format("yyyyMMdd-HHmmss",new Date())+".csv");
        List<Row> snapshot=new ArrayList<>(rows);
        csvChoice=uri->{
            rows.clear();
            rows.addAll(snapshot);
            if(uri==null){record(r,true,back);return;}
            if(!"content".equals(uri.getScheme())){
                notice("CSV 出力","この保存先には書き込めません。",back);return;
            }
            start(CSV,r,"",uri.toString(),null,back);
        };
        try{startActivityForResult(intent,SAVE_CSV);}
        catch(ActivityNotFoundException | SecurityException e){
            csvChoice=null;
            notice("CSV 出力","保存先を選ぶアプリがありません。",back);
        }
    }
    // The destination stays on the Java side. Close the stream before reporting success.
    private static final class CsvJob implements java.io.Closeable {
        final ContentResolver resolver;
        final Uri target;
        final android.os.CancellationSignal signal;
        ConversationCsv writer;
        CsvJob(ContentResolver resolver,Uri uri,android.os.CancellationSignal cancel){
            this.resolver=resolver;target=uri;signal=cancel;
        }
        void open() throws java.io.IOException {
            android.content.res.AssetFileDescriptor fd=resolver.openAssetFileDescriptor(target,"wt",signal);
            if(fd==null)throw new java.io.IOException();
            try{writer=new ConversationCsv(fd.createOutputStream());}
            finally{if(writer==null)fd.close();}
        }
        public void close() throws java.io.IOException {if(writer!=null)writer.close();}
    }
    private final ThreadLocal<CsvJob> csvJob=new ThreadLocal<>();
    int exportCsv(long id,String path,String key,String peer,ContentResolver resolver,Uri uri,
                  android.os.CancellationSignal signal){
        try(CsvJob job=new CsvJob(resolver,uri,signal)){
            csvJob.set(job);
            return perform(id,CSV,path,key,peer,0L,"","",null,0,0);
        }catch(java.io.IOException e){return -90;}
        finally{csvJob.remove();}
    }
    private boolean csvRow(String name,String phone,String address,String body,long timestamp,boolean outgoing,int count){
        CsvJob job=csvJob.get();
        try{
            job.signal.throwIfCanceled();
            if(job.writer==null)job.open();
            job.writer.add(name,phone,address,body,timestamp,outgoing,count);
            return true;
        }catch(java.io.IOException | RuntimeException e){return false;}
    }
    private void camera(boolean safety,Runnable back,Scanner.Listener listener){
        reset(safety?"安全番号の QR を中央に映す":"リンク用 QR を中央に映す");
        viewBack=back;
        FrameLayout frame=new FrameLayout(this);
        frame.setBackgroundColor(0xff162e3c);
        page.addView(frame,new LinearLayout.LayoutParams(-1,dp(316)));
        SurfaceView preview=new SurfaceView(this);
        frame.addView(preview,new FrameLayout.LayoutParams(-1,-1,Gravity.CENTER));
        label("余白を含めて QR 全体を映してください").setTextSize(13);
        button("ピントを合わせる",v->{if(scanner!=null)scanner.refocus();});
        button("中止",v->back.run());
        scanner=new Scanner(preview,safety,value->{
            scanner=null;
            updateDisplay();
            if(active)listener.done(value);
        });
        updateDisplay();
    }
    private void scan(){
        camera(false,this::menu,value->{
            if(value==null){ready("読み取り終了。カメラと QR の表示を確認してください。");return;}
            if(value.isEmpty()){ready("QR を読み取りましたが、Signal の端末リンク用ではありません。");return;}
            reset("端末をリンクしますか？");
            label("この QR を表示した端末で今後のメッセージが読めるようになります。自分の端末であることを確認してください。過去の履歴は転送しません。");
            button("中止",v->menu());
            button("この端末をリンク",v->start(LINK,null,"",value));
            expiry=()->ready("読み取りから時間が経ちました。新しい QR を読み取ってください。");
            page.postDelayed(expiry,45000);
        });
    }
    private void linkedList(){
        reset("リンク済み端末　"+devices.size()+" 台");
        for(String d:devices)label(d);
        button("戻る",v->menu());
    }
    private EditText digits(int max,boolean password){
        EditText field=new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER |
            (password?InputType.TYPE_NUMBER_VARIATION_PASSWORD:0));
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnEditorActionListener((v,action,event)->true);
        edit=field;
        control(field);
        return field;
    }
    private void number(){
        reset("保存・再読込 OK");
        label("日本の携帯番号を先頭の 0 から入力。海外は国番号を含む数字だけを入力。");
        EditText field=digits(15,false);
        field.setHint("電話番号");
        button("番号を確認",v->{
            String n=field.getText().toString();
            if(!n.matches("[0-9]{7,15}")){status.setText("番号を確認してください");return;}
            if(n.startsWith("0")){
                if(!n.matches("0[789]0[0-9]{8}")){status.setText("国内の携帯番号は11桁です");return;}
                n="81"+n.substring(1);
            }
            confirmSms("+"+n,"");
        });
        button("戻る",v->stop());
    }
    private void confirmSms(String phone,String captcha){
        reset("SMS の送信先を確認");
        label(phone);
        label("登録完了時に旧端末の登録が外れます。履歴は復元されません。登録ロック付きの番号は未対応です。");
        button("中止",v->stop());
        button("この番号に SMS を依頼",v->start(SMS,null,phone,captcha));
    }
    private void code(String message){
        reset(message);
        waitingSms=true;
        label("SMS の6桁を入力。別画面から戻ったら「登録状態を確認」で再開できます。");
        EditText field=digits(6,true);
        field.setHint("6桁");
        button("登録内容を確認",v->{
            String value=field.getText().toString();
            if(!value.matches("[0-9]{6}")){status.setText("6桁を入力してください");return;}
            reset("この端末をメインに登録しますか？");
            label("今のメイン端末では使えなくなります。過去の履歴は引き継げません。");
            button("戻る",w->code("認証待ち"));
            button("登録を確定する",w->start(CONFIRM,null,"",value));
        });
        button("入力を取りやめる",v->start(ABANDON,null,"",""));
    }
    private void captcha(String phone){
        reset("画像認証が必要です");
        button("中止",v->stop());
        label("Signal の認証ページを開きます。完了後にこのアプリへ戻ります。");
        button("ブラウザで認証",v->{
            awaitingBrowser=true;
            challengeNumber=phone;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://signalcaptchas.org/registration/generate.html")));
            }catch(ActivityNotFoundException e){
                awaitingBrowser=false;
                challengeNumber=null;
                status.setText("ブラウザがありません");
            }
        });
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(!awaitingBrowser || current!=0 || !Intent.ACTION_VIEW.equals(intent.getAction()))return;
        String token=intent.getDataString();
        intent.setData(null);
        if(token==null || !token.startsWith("signalcaptcha://") || token.length()>16384)return;
        awaitingBrowser=false;
        String phone=challengeNumber;
        challengeNumber=null;
        confirmSms(phone,token);
    }
    private void list(String message,boolean sent){
        reset(message);
        menuSource=()->list(message,sent);
        if(rows.isEmpty())label("表示できる個別メッセージはありません。");
        for(Row r:rows){
            String media=r.images.length==0?"":"［添付 "+r.images.length+"］";
            button(r.title()+"\n"+media+r.body.substring(0,Math.min(32,r.body.length())),v->
                compose(r,sent?NEW:SEND,"",()->list(message,sent)));
        }
        button("戻る",v->stop());
    }
    private void compose(Row r,int op,String draft,Runnable back){
        compose(r,op,draft,back,null);
    }
    private void compose(Row r,int op,String draft,Runnable back,Picture attached){
        reset(r.ts==0?r.recipient():r.title());
        if(r.ts!=0 && !r.body.isEmpty())label(r.body);
        for(int i=0;i<r.images.length;i++){
            final int slot=i;
            int size=r.images[i];
            if(size<=0){label(size==-2?"画像は 8 MiB を超えています":"この添付は未対応です");continue;}
            button("画像 "+(i+1)+" を開く　"+((size+1023)/1024)+" KiB",v->{
                String text=edit.getText().toString();
                start(op==SEND?IN_IMAGE:OUT_IMAGE,r,"",Integer.toString(slot),null,
                    ()->compose(r,op,text,back,attached));
            });
        }
        if(r.images.length>0)label("未保存の画像は開くときに通信します。");
        edit=new EditText(this);
        edit.setHint(op==SEND?"返信を入力":"本文を入力");
        edit.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        edit.setMaxLines(4);
        edit.setText(draft);
        edit.setSelection(draft.length());
        control(edit);
        if(attached!=null){
            showPicture(attached,120);
            if(attached.bytes.length>160*1024)button("軽くする（JPEG）",v->{
                String text=edit.getText().toString();
                try{
                    Picture small=attached.jpeg(false);
                    if(small.bytes.length<attached.bytes.length)compose(r,op,text,back,small);
                    else status.setText("元の画像の方が小さいため変更しませんでした");
                }catch(java.io.IOException | RuntimeException | OutOfMemoryError e){status.setText("縮小できませんでした");}
            });
            button("添付を外す",v->compose(r,op,edit.getText().toString(),back,null));
        }else{
            button("画像を添付",v->{
                String text=edit.getText().toString();
                chooseFile(null,(file,error)->{
                    compose(r,op,text,back,file);
                    if(error!=null)status.setText(error);
                });
            });
        }
        button("送信内容を確認",v->{
            String text=edit.getText().toString();
            if((attached==null && text.trim().isEmpty()) || text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>1000){
                status.setText("本文か画像が必要です。本文は最大1000バイト");
                return;
            }
            reset("この内容で送信しますか？");
            label(r.recipient());
            if(attached!=null){
                showPicture(attached,140);
                label("撮影場所などの情報が含まれる場合があります。");
            }
            if(!text.trim().isEmpty())label(text);
            label("名前だけでは本人確認できません。プロフィールが共有される場合があります。");
            button("書き直す",w->compose(r,op,text,back,attached));
            button("送信を確定",w->start(op,r,"",text,attached,null));
            button("取りやめる",w->back.run());
        });
        button("安全番号を確認",v->{
            String text=edit.getText().toString();
            record(r,false,()->compose(r,op,text,back,attached));
        });
        button("この相手の履歴を CSV 出力",v->{
            String text=edit.getText().toString();
            record(r,true,()->compose(r,op,text,back,attached));
        });
        button("一覧へ",v->back.run());
    }
    private void showPicture(Picture file,int height){
        ImageView image=new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackgroundColor(0xff122834);
        image.setImageBitmap(file.preview);
        image.setContentDescription("画像のプレビュー");
        page.addView(image,new LinearLayout.LayoutParams(-1,dp(height)));
        label(file.title());
    }
    private void viewer(Picture file,Runnable back,String title){
        reset(title);
        viewBack=back;
        if(file!=null){
            showPicture(file,270);
            button("保存先を選ぶ",v->chooseFile(file,(saved,error)->
                viewer(file,back,error!=null?error:saved==null?"画像":"画像を保存しました")));
        }
        button("メッセージに戻る",v->back.run());
    }
    // The external picker pauses us. Retain just this action in memory, with no network task.
    private interface FileResult {void done(Picture file,String error);}
    private static final class Selection {
        final Picture export;
        final boolean square;
        final FileResult done;
        final List<Row> snapshot;
        Selection(Picture file,FileResult callback,List<Row> rows,boolean crop){
            square=crop;
            export=file;done=callback;snapshot=new ArrayList<>(rows);
        }
    }
    private Selection selecting;
    private Runnable resumeSelection,viewBack;
    private void chooseFile(Picture export,FileResult callback){
        chooseFile(export,callback,false);
    }
    private void chooseFile(Picture export,FileResult callback,boolean square){
        if(selecting!=null || current!=0)return;
        boolean save=export!=null;
        Intent intent=new Intent(save?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
        intent.setType(save?export.mime:"image/*");
        if(save)intent.putExtra(Intent.EXTRA_TITLE,export.filename());
        selecting=new Selection(export,callback,rows,square);
        if(!save && intent.resolveActivity(getPackageManager())==null){
            intent.setAction(Intent.ACTION_GET_CONTENT);
            if(intent.resolveActivity(getPackageManager())==null){
                intent=new Intent(Intent.ACTION_PICK,android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                intent.putExtra(Intent.EXTRA_LOCAL_ONLY,true);
            }
        }
        try{startActivityForResult(intent,save?SAVE_FILE:OPEN_FILE);}
        catch(ActivityNotFoundException | SecurityException e){
            selecting=null;
            callback.done(null,save?"保存先を選ぶアプリがありません":"画像を選ぶアプリがありません");
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==SAVE_CSV){
            CsvChoice choice=csvChoice;
            csvChoice=null;
            if(choice==null)return;
            Uri target=result==RESULT_OK && data!=null?data.getData():null;
            if(active)choice.done(target);
            else resumeSelection=()->choice.done(target);
            return;
        }
        Selection s=selecting;
        if(s==null || request!=(s.export==null?OPEN_FILE:SAVE_FILE))return;
        selecting=null;
        Uri uri=result==RESULT_OK && data!=null?data.getData():null;
        Runnable action=()->{
            rows.clear();
            rows.addAll(s.snapshot);
            if(uri==null){s.done.done(null,null);return;}
            fileJob(s,uri);
        };
        if(active)action.run();
        else resumeSelection=action;
    }
    private void fileJob(Selection s,Uri uri){
        if(!active || current!=0)return;
        final long id=sequence.incrementAndGet();
        setCurrent(id);
        operation=FILE_IO;
        final android.os.CancellationSignal signal=new android.os.CancellationSignal();
        query=signal;
        boolean save=s.export!=null;
        reset(save?"画像を保存中…":"画像を読み込み中…");
        waiting(FILE_IO,false);
        expiry=signal::cancel;
        page.postDelayed(expiry,30000);
        new Thread(()->{
            Picture file=null;
            try{
                signal.throwIfCanceled();
                if(save){
                    s.export.export(getContentResolver(),uri,signal);
                    file=s.export;
                }else{
                    Picture input=Picture.open(getContentResolver(),uri,signal);
                    file=s.square?input.jpeg(true):input;
                }
            }catch(java.io.IOException | RuntimeException | OutOfMemoryError ignored){}
            Picture outcome=file;
            runOnUiThread(()->{
                if(!active || current!=id)return;
                setCurrent(0);query=null;
                s.done.done(outcome,outcome!=null?null:save?"画像を保存できませんでした":
                    "読込失敗。JPEG・PNG・WebP・GIF、8 MiB までです");
            });
        },"local-image").start();
    }
    private final ThreadLocal<Picture> downloaded=new ThreadLocal<>();
    // Called from JNI on the foreground worker after attachment verification.
    private boolean picture(long id,byte[] bytes){
        try{
            downloaded.set(Picture.decode(bytes));
            return true;
        }catch(java.io.IOException | RuntimeException | OutOfMemoryError ignored){return false;}
    }
    static String secret(File db,SharedPreferences prefs){
        String key=prefs.getString("db",null);
        if(key==null){
            if(db.exists())throw new IllegalStateException();
            byte[] data=new byte[32];
            new SecureRandom().nextBytes(data);
            StringBuilder hex=new StringBuilder(64);
            String digits="0123456789abcdef";
            for(byte b:data)hex.append(digits.charAt((b&255)>>>4)).append(digits.charAt(b&15));
            Arrays.fill(data,(byte)0);
            key=hex.toString();
            if(!prefs.edit().putString("db",key).commit())throw new IllegalStateException();
        }
        return key;
    }
    private String progressTitle(int op){
        switch(op){
            case RECEIVE:return "新着を受信中…";
            case SEND:case NEW:return "送信中…";
            case IN_IMAGE:case OUT_IMAGE:return "画像を開いています…";
            case CSV:return "CSV を保存中…";
            case SEAL:case PEOPLE:case MARK:case UNMARK:case COMPARE:return "端末内の情報を確認中…";
            case PROFILE:return "プロフィールを取得中…";
            case SAVE_PROFILE:return "プロフィールを保存中…";
            case CHECK:return "端末内で保存を確認中…";
            case SYNC:return "電話帳を照合中…";
            case LINK:return "リンクを依頼中…";
            case DEVICES:return "リンク済み端末を確認中…";
            case PHONE:case USERNAME:return "宛先を検索中…";
            default:return "処理中…";
        }
    }
    private void scene(int op){
        MailScene.Kind kind=op==RECEIVE?MailScene.Kind.RECEIVE:
            op==SEND || op==NEW?MailScene.Kind.SEND:MailScene.Kind.COUNTER;
        page.addView(new MailScene(this,kind),new LinearLayout.LayoutParams(-1,-2));
    }
    private void waiting(int op,boolean photo){
        scene(op);
        if((op==SEND || op==NEW) && photo)
            label("写真を送っています。完了まで携帯を開いたまま、この画面でお待ちください。");
        button("中止",v->stop());
    }
    private void start(int op,Row r,String phone,String text){
        start(op,r,phone,text,null,null);
    }
    private void start(int op,Row r,String phone,String text,Picture file,Runnable returnTo){
        if(!active || current!=0 || !((android.os.PowerManager)getSystemService(POWER_SERVICE)).isInteractive())return;
        if(!running.compareAndSet(false,true)){status.setText("前の処理の終了をお待ちください");return;}
        final long id=sequence.incrementAndGet();
        setCurrent(id);
        operation=op;
        interruptedSend=0;
        profileData=null;
        final android.os.CancellationSignal signal=new android.os.CancellationSignal();
        query=signal;
        devices.clear();
        if(returnTo==null)rows.clear();
        final boolean records=op==PEOPLE || op==SEAL || (op>=MARK && op<=CSV);
        reset(progressTitle(op));
        waiting(op,file!=null);
        new Thread(null,()->{
            int result=-90;
            try {
                File db=new File(getNoBackupFilesDir(),"account.db");
                String key=secret(db,prefs);
                if(op==CHECK)prefs.edit().putBoolean("checking",true).commit();
                String data=text;
                if(op==SYNC){
                    Runnable abort=signal::cancel;
                    page.postDelayed(abort,15000);
                    try{data=readPhonebook(signal);}
                    finally{page.removeCallbacks(abort);}
                    signal.throwIfCanceled();
                }
                if(op==SYNC && data.equals("[]"))result=-32;
                else if(op==CSV)result=exportCsv(id,db.getAbsolutePath(),key,r.peer,getContentResolver(),Uri.parse(text),signal);
                else result=perform(id,op,db.getAbsolutePath(),key,r==null?phone:r.peer,r==null?0:r.ts,records || r==null?"":r.body,data,
                    file==null?null:file.bytes,file==null?0:file.width,file==null?0:file.height);
            } catch(LinkageError ignored) {
                result=-91;
            } catch(RuntimeException ignored) {
                result=op==SYNC?-31:-90;
            } finally {
                if(op==CHECK)prefs.edit().remove("checking").commit();
                running.set(false);
            }
            SafetyCard card=takeSafety();
            Picture image=downloaded.get();
            downloaded.remove();
            final int outcome=result;
            runOnUiThread(()->{
                // A stopped worker may still confirm it never sent, or already got an ACK.
                // Only refine the notice. Never resume a job or replace a later screen.
                if(interruptedSend==id){
                    interruptedSend=0;
                    if(current==0 && atHome && !isFinishing() && !isDestroyed())delivery(outcome);
                    return;
                }
                if(!active || current!=id)return;
                setCurrent(0);
                query=null;
                if(op==PEOPLE){
                    if(outcome<0)notice("履歴を開けません","端末内の保存状態を確認してください。",this::menu);
                    else recordList(text.equals("csv"),0);
                }else if(op==CSV){
                    notice("CSV 出力",outcome>0?outcome+" 件を CSV に保存しました。":
                        outcome==0 || outcome==-75?"出力できる履歴がありません。空のファイルは削除してください。":
                        "保存できませんでした。途中までのファイルがあれば削除してください。",returnTo);
                }else if(records)showSeal(r,card,op,outcome,returnTo);
                else if(op==PROFILE || op==SAVE_PROFILE)finishProfile(op,outcome,image);
                else if(returnTo!=null){
                    if(outcome==0 && image!=null)viewer(image,returnTo,"画像");
                    else viewer(null,returnTo,outcome==-41?"画像の形式または大きさに対応していません":
                        "画像を取得できません。通信状態や保存期限を確認してください。");
                }else finishJob(op,outcome,phone);
            });
        },"foreground",8*1024*1024).start();
    }
    private void finishJob(int op,int result,String phone){
        if(op==SEND || op==NEW){
            delivery(result);
        }else if(op==OPEN || op==RECEIVE || op==SENT){
            if(result<0)ready("処理未完了。保存内容を確認してください。");
            else list((op==SENT?"送信済み ":"受信箱 ")+rows.size()+" 件（最新50件まで）"+(result>0?"　対象外 "+result+" 件":""),op==SENT);
        }else if(op==SYNC || op==BOOK || op==PHONE || op==USERNAME){
            if(result<0){
                ready(result==-31?"電話帳を読み取れません":result==-32?"電話番号がありません。前の一覧を残しました。":
                    result==-10?error(result):op==SYNC?"照合未完了。連絡先を確認してください。":
                    op==BOOK?"連絡先を開けません":"検索できません。入力と通信を確認してください。");
            }else if(rows.isEmpty()){
                reset(op==BOOK?"連絡先は空です":op==SYNC?"同期完了　該当する相手は 0 件です":"相手が見つかりません");
                button("電話帳を同期",v->confirmSync());
                button("番号で探す",v->search(PHONE));
                button("ユーザーネームで探す",v->search(USERNAME));
                button("戻る",v->stop());
            }else{
                java.text.Collator collator=java.text.Collator.getInstance(Locale.JAPAN);
                Collections.sort(rows,(a,b)->collator.compare(a.name,b.name));
                contacts(0);
            }
        }else if(op==LINK){
            uncertainLink=result<0 && result!=-30;
            ready(result==-30?"リンク用の QR を確認してください":uncertainLink?"結果不明。リンク済み端末を確認してください。":
                "リンク情報を送信しました。相手端末で完了後、リンク済み端末を確認してください。");
        }else if(op==DEVICES){
            if(result<0)ready("リンク済み端末を取得できません");
            else{uncertainLink=false;linkedList();}
        }else if(result==0){
            unknownRegistration=false;
            waitingSms=false;
            if(op==ABANDON)home("認証待ちを終了しました");
            else number();
        }else if(result==1){
            unknownRegistration=false;
            waitingSms=false;
            ready(op==CONFIRM?"メイン端末の登録完了":"メイン端末として登録済み");
        }else if(result==2){
            code("SMS 認証待ち");
        }else if(result==-15){
            code("コードを確認してください");
        }else if(result==-11){
            captcha(phone);
        }else{
            waitingSms=false;
            if(op==CONFIRM && (result==-1 || result<=-90))result=-18;
            unknownRegistration=result==-18;
            home(error(result));
        }
    }
    private String error(int n){
        switch(n){
            case -10:return "番号の形式が正しくありません";
            case -12:return "プッシュ認証は未対応です";
            case -13:return "登録ロックのため停止。PIN 認証は未対応です";
            case -14:return "回数制限です。続けて試さないでください";
            case -16:return "認証待ちの期限が切れました";
            case -17:return "SMS の依頼を受け付けられませんでした";
            case -18:return "登録結果不明。再登録せず、登録状態を確認してください";
            case -19:return "別の登録があります。上書きしません";
            case -20:return "通信を確認してください。SMS は自動再依頼しません";
            case -90:return "保存の準備に失敗 E90";
            case -91:return "JNI 呼び出し失敗 E91";
            case -99:return "処理が時間切れです E99";
            default:return (n<=-100?"保存試験で停止 E":"処理未完了 E")+(-n);
        }
    }
    private void item(long id,String peer,long ts,String name,String body,int[] sizes){
        runOnUiThread(()->{if(active && current==id)rows.add(new Row(peer,ts,name,body,sizes));});
    }
    private void person(long id,String peer,String name,String number){
        runOnUiThread(()->{if(active && current==id)rows.add(new Row(peer,0,name,number));});
    }
    private void linked(long id,int index,String name){
        runOnUiThread(()->{if(active && current==id)devices.add("端末 "+index+"　"+name);});
    }
    private void stop(){
        long id=current;
        setCurrent(0);
        profileData=null;
        if(query!=null){query.cancel();query=null;}
        if(id!=0 && (operation==SEND || operation==NEW)){
            interruptedSend=id;
            uncertain=true;
        }
        if(id!=0 && operation==LINK)uncertainLink=true;
        if(id!=0 && operation==CONFIRM)unknownRegistration=true;
        if(active){awaitingBrowser=false;challengeNumber=null;}
        if(id!=0 && operation!=FILE_IO)cancel(id);
        rows.clear();
        devices.clear();
        if(registered){
            ready(id!=0 && operation==CSV?"CSV 出力を中止しました。途中までのファイルがあれば削除してください。":
                id!=0 && operation==SAVE_PROFILE?"更新結果はプロフィールを開き直して確認してください。":uncertain?"送信結果不明。自動再送しません。":
                uncertainLink?"リンク結果不明。端末一覧を確認してください。":"ひそか");
            return;
        }
        home(!loaded?"JNI 読込失敗 E92":unknownRegistration?error(-18):
            uncertain?"送信結果不明。自動再送しません。":waitingSms?"認証待ち。保存・登録状態の確認で再開":
            prefs.getBoolean("checking",false)?"前回保存試験が中断 E93":
            "ひそか　メイン端末");
    }
    private final BroadcastReceiver off=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){stop();}
    };
    @Override protected void onCreate(Bundle b){
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        scroll=new ScrollView(this);
        page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(10),dp(8),dp(10),dp(8));
        scroll.setBackgroundColor(0xfff4efde);
        scroll.addView(page);
        setContentView(scroll);
        prefs=getSharedPreferences("session",MODE_PRIVATE);
        setIntent(new Intent());
        try{System.loadLibrary("c++_shared");System.loadLibrary("kyftext");loaded=true;}catch(LinkageError ignored){}
        stop();
    }
    @Override protected void onResume(){
        super.onResume();
        active=true;
        registerReceiver(off,new IntentFilter(Intent.ACTION_SCREEN_OFF));
        if(!started && loaded && !prefs.getBoolean("checking",false)
                && new File(getNoBackupFilesDir(),"account.db").exists()){
            start(CHECK,null,"","");
        }
        started=true;
        if(resumeSelection!=null){
            Runnable action=resumeSelection;
            resumeSelection=null;
            action.run();
        }
    }
    @Override protected void onPause(){
        active=false;
        unregisterReceiver(off);
        stop();
        super.onPause();
    }
    @Override public void onBackPressed(){
        if(viewBack!=null)viewBack.run();
        else if(!atHome)stop();
        else finish();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(!focused)menuPress.reset();
    }
    @Override public boolean dispatchKeyEvent(KeyEvent event){
        int code=event.getKeyCode();
        boolean checking=choosingKey;
        boolean toggle=registered && (menuSource!=null || inMenu) && MenuKey.matches(code,menuKey());
        if(active && current==0 && (checking || toggle) && MenuKey.allowed(code) &&
                !(getCurrentFocus() instanceof EditText)){
            if(menuPress.released(event.getAction(),code,event.getRepeatCount(),event.isCanceled())){
                if(checking)showMenuKey(code,event.getScanCode());
                else if(inMenu)onBackPressed();
                else menu();
            }
            return true;
        }
        menuPress.reset();
        return super.dispatchKeyEvent(event);
    }
    @Override public boolean onKeyDown(int code,KeyEvent e){
        if(code==KeyEvent.KEYCODE_CLEAR && !(getCurrentFocus() instanceof EditText)){onBackPressed();return true;}
        return super.onKeyDown(code,e);
    }
}
