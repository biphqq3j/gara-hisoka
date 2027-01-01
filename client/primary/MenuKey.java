package com.github.biphqq3j.gara_hisoka;

import android.view.KeyEvent;

// KYF33 upper-left phonebook key reports KEYCODE_F1 (131), scan code 59.
final class MenuKey {
    static final int DEFAULT=KeyEvent.KEYCODE_F1;
    private int pressed=-1;

    static boolean allowed(int code){
        return code==KeyEvent.KEYCODE_MENU || code==KeyEvent.KEYCODE_CONTACTS ||
            code==KeyEvent.KEYCODE_SOFT_LEFT || code==KeyEvent.KEYCODE_SOFT_RIGHT ||
            (code>=KeyEvent.KEYCODE_F1 && code<=KeyEvent.KEYCODE_F12);
    }
    static boolean matches(int code,int choice){
        return code==KeyEvent.KEYCODE_MENU || (code==choice && allowed(code));
    }
    void reset(){pressed=-1;}
    boolean released(int action,int code,int repeat,boolean canceled){
        boolean ok=action==KeyEvent.ACTION_UP && !canceled && pressed==code && allowed(code);
        pressed=action==KeyEvent.ACTION_DOWN && !canceled && repeat==0 && allowed(code)?code:-1;
        return ok;
    }
}
