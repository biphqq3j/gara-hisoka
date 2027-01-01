#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
fail(){ echo "$*" >&2; exit 1; }
source scripts/sdk.sh
mkdir -p build
work=$(mktemp -d build/menu.XXXXXXXX)
trap 'rm -rf -- "$work"' EXIT
cat >"$work/MenuTest.java" <<'JAVA'
package com.github.biphqq3j.gara_hisoka;

import static android.view.KeyEvent.*;

final class MenuTest {
    public static void main(String[] args){
        MenuKey key=new MenuKey();
        assert MenuKey.DEFAULT==131;
        assert MenuKey.matches(KEYCODE_F1,MenuKey.DEFAULT);
        assert MenuKey.matches(KEYCODE_MENU,MenuKey.DEFAULT);
        assert !MenuKey.matches(KEYCODE_F1,KEYCODE_F2);
        assert !MenuKey.matches(KEYCODE_F2,MenuKey.DEFAULT);
        for(int code:new int[]{KEYCODE_F1,KEYCODE_F2,KEYCODE_F3,KEYCODE_F4,KEYCODE_F11,
                KEYCODE_F12,KEYCODE_MENU,KEYCODE_SOFT_LEFT,KEYCODE_SOFT_RIGHT,KEYCODE_CONTACTS}){
            assert MenuKey.matches(code,code);
            assert MenuKey.matches(KEYCODE_MENU,code);
            assert !key.released(ACTION_UP,code,0,false);
            assert !key.released(ACTION_DOWN,code,0,false);
            assert key.released(ACTION_UP,code,0,false);
            assert !key.released(ACTION_UP,code,0,false);
            key.released(ACTION_DOWN,code,0,false);
            key.released(ACTION_DOWN,code,1,false);
            assert !key.released(ACTION_UP,code,0,false);
            key.released(ACTION_DOWN,code,0,false);
            assert !key.released(ACTION_UP,code,0,true);
            key.released(ACTION_DOWN,code,0,false);
            key.reset();
            assert !key.released(ACTION_UP,code,0,false);
        }
        assert !MenuKey.matches(KEYCODE_F2,KEYCODE_F1);
        for(int code:new int[]{KEYCODE_UNKNOWN,KEYCODE_0,KEYCODE_9,KEYCODE_A,KEYCODE_ENTER,
                KEYCODE_DPAD_CENTER,KEYCODE_DPAD_UP,KEYCODE_CALL,KEYCODE_ENDCALL,KEYCODE_BACK,KEYCODE_CLEAR}){
            assert !MenuKey.matches(code,code);
            key.released(ACTION_DOWN,code,0,false);
            assert !key.released(ACTION_UP,code,0,false);
        }
        System.out.println("Menu key tests OK");
    }
}
JAVA
javac --release 8 -encoding UTF-8 -classpath "$platform" -d "$work" client/primary/MenuKey.java "$work/MenuTest.java"
java -ea -cp "$work" com.github.biphqq3j.gara_hisoka.MenuTest
