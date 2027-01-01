#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
fail(){ echo "$*" >&2; exit 1; }
source scripts/sdk.sh
mkdir -p build
work=$(mktemp -d "$PWD/build/jni.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
(cd client/native && cargo test --lib --locked && cargo build --lib --locked)
cat >"$work/Main.java" <<'JAVA'
package com.github.biphqq3j.gara_hisoka;
public class Main {
    public static void main(String[] args) throws Exception {
        System.loadLibrary("kyftext");
        Manual m=new Manual();
        // Only local status checks on a new temporary database. No account or network.
        String key="53".repeat(32);
        m.cancel(1);
        if(m.perform(1,5,args[0],key,"",0L,"","",null,0,0)!=-1)throw new AssertionError();
        for(int job=2;job<=3;job++){
            if(m.perform(job,5,args[0],key,"",0L,"","",null,0,0)!=0)
                throw new AssertionError("local storage");
        }
        try(ConversationCsv file=new ConversationCsv(new java.io.FileOutputStream(args[0]+".csv"))){
            for(int i=0;i<68;i++){
                file.add("架空,の相手","+12025550124","00000000-0000-4000-8000-000000000002",
                         i<2?"あい":"あい,\"改行\n二行目",i,(i%2)==1,i==0?2:0);
            }
            file.add(" =1+1","+12025550123","","@test",1234,false,0);
            file.add("＋", "","","\t-42",1234,true,0);
        }
        System.out.println("Local JNI storage, reopening and cancellation OK");
    }
}
class Manual {
    native void cancel(long id);
    native int perform(long id,int op,String path,String key,String peer,long ts,String body,String draft,byte[] image,int width,int height);
}
JAVA
javac -d "$work" "$work/Main.java" client/primary/ConversationCsv.java
# Match the stack requested by the Android foreground worker in Manual.java.
java -Xss8m -Djava.library.path="$PWD/client/native/target/debug" -cp "$work" com.github.biphqq3j.gara_hisoka.Main "$work/synthetic.db"
python3 - "$work/synthetic.db.csv" <<'PYCSV'
import csv,sys
with open(sys.argv[1],"rb") as f:
    raw=f.read()
    assert raw.startswith(b"\xef\xbb\xbf") and raw.endswith(b"\r\n")
with open(sys.argv[1],encoding="utf-8-sig",newline="") as f:
    header,*rows=csv.reader(f,strict=True)
assert header==["相手名","電話番号","Signal ID","メッセージ本文","日時","送受信","添付数"]
assert len(rows)==70 and all(len(r)==7 for r in rows)
assert all(r[:2]==["架空,の相手","'+12025550124"] for r in rows[:68])
assert all(r[2]=="00000000-0000-4000-8000-000000000002" for r in rows[:68])
assert rows[-2][2]==rows[-1][2]==""
assert [r[5] for r in rows[:68]].count("送信")==34
assert [r[5] for r in rows[:68]].count("受信")==34
assert rows[0][3]=="あい" and rows[0][6]=="2" and rows[67][4].split(".")[-1][:3]=="067"
assert all(r[3]=='あい,"改行\n二行目' for r in rows[2:68])
assert rows[-2][:2]==["' =1+1","'+12025550123"] and rows[-2][3]=="'@test"
assert rows[-1][0]=="'＋" and rows[-1][3]=="'\t-42"
print("CSV round trip, direction, date, quoted text and spreadsheet prefixes OK")
PYCSV
