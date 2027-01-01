package com.github.biphqq3j.gara_hisoka;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

// One writer per export. No intermediate files or whole-conversation buffers.
final class ConversationCsv implements Closeable {
    private final BufferedWriter out;
    private final SimpleDateFormat date=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z",Locale.US);

    ConversationCsv(OutputStream stream) throws IOException {
        out=new BufferedWriter(new OutputStreamWriter(stream,StandardCharsets.UTF_8));
        out.write('\ufeff');
        line("相手名","電話番号","Signal ID","メッセージ本文","日時","送受信","添付数");
    }
    void add(String name,String number,String id,String body,long timestamp,boolean outgoing,int count) throws IOException {
        line(name,number,id,body,date.format(new Date(timestamp)),outgoing?"送信":"受信",Integer.toString(count));
    }
    private static boolean needsPrefix(String s){
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if("=+-@＝＋－＠\t\r\n".indexOf(c)>=0)return true;
            if(c>32 && !Character.isSpaceChar(c) && Character.getType(c)!=Character.FORMAT)return false;
        }
        return false;
    }
    private void line(String... fields) throws IOException {
        for(int i=0;i<fields.length;i++){
            if(i!=0)out.write(',');
            out.write('"');
            String field=fields[i];
            if(needsPrefix(field))out.write('\'');
            out.write(field.replace("\"","\"\""));
            out.write('"');
        }
        out.write("\r\n");
    }
    @Override public void close() throws IOException {out.close();}
}
