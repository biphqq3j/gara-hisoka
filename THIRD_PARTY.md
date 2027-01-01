# 出典とライセンス

本リポジトリで公開するアプリ本体と改変パッチには [GNU AGPL バージョン 3 のみ](LICENSE)（`AGPL-3.0-only`）を適用します。上流の著作権表示・改変日・商標帰属は [NOTICE](NOTICE) を参照してください。第三者のコード、許諾文書、商標について上流の権利や条件は変わりません。

## リポジトリに含めた改変

| 上流の版 | 変更と配布物 | ライセンス |
| --- | --- | --- |
| [Presage / presage-store-sqlite](https://github.com/whisperfish/presage/tree/ce0802f902dfab4ab44111edef0e6a1b25cd0331) | 登録、受信対象の選別、プロフィール、添付、保存、履歴と安全番号の記録。[基本差分](client/presage.patch)と[履歴差分](client/history.patch) | AGPL-3.0-only |
| [libsignal-service-rs](https://github.com/whisperfish/libsignal-service-rs/tree/e4b545d588102fb21782c88cfef8e2e9f29d45d4) | プロフィールと画像の転送、エラー処理などの[差分](client/service.patch) | AGPL-3.0-only |

上流コードの一部を含む差分を公開し、[準備スクリプト](scripts/prepare-client.sh)で固定した版に適用します。[libsignal v0.108.2](https://github.com/signalapp/libsignal/tree/956e1cab1d68291c92f2fcca3c29ec6c3b367e28) は Signal Messenger, LLC などが開発したコードです。依存する AGPL 対象クレートを利用し、libsignal 自体は改変していません。[提供元](https://github.com/signalapp/libsignal)は Signal 製品外での利用をサポートしていません。

## ビルド時に取得するもの

- [固定した依存情報](client/native/Cargo.lock)と [Rust の依存一覧](DEPENDENCIES.md) を参照してください。準備後に `python3 scripts/dependencies.py > DEPENDENCIES.md` で一覧を更新できます。宣言の一覧にはビルド用パッケージも含まれ、ネイティブライブラリや個々の同梱ファイルの条件は別途確認が必要です。
- [rusqlite フォーク](https://github.com/whisperfish/rusqlite/tree/2a42b3354c9194700d08aa070f70a131a470e7dc)の libsqlite3-sys に対して、Android の C の char 型に合わせて戻り値の型を 3 か所置き換えます。[MIT 表示](LICENSES/rusqlite-MIT.txt)と [SQLCipher の条件](LICENSES/SQLCipher.txt)を収録しました。同じリポジトリの sqlcipher-crypto-provider は個別のライセンス宣言がありません。ルートには MIT の表示がありますが、このメンバーへの適用範囲は未確認です。このリポジトリに同メンバーのソースやバイナリは含めていません。
- QR 読み取りに [ZXing Core 3.3.3](https://repo.maven.apache.org/maven2/com/google/zxing/core/3.3.3/)（ZXing authors、[Apache-2.0](LICENSES/Apache-2.0.txt)）と [quircs 0.10.3](https://crates.io/crates/quircs/0.10.3) を使用します。ZXing は [SHA-256 を照合](scripts/barcode.sh)します。quircs の宣言は MIT ですが、実際の配布物には [ISC 型の許諾文](LICENSES/quircs.txt)があり、その原文を収録しました。
- cssparser、cssparser-macros、dtoa-short、hpke-rs、hpke-rs-crypto、selectors は [MPL 2.0](LICENSES/MPL-2.0.txt) の対象です。個別ファイルの条件を保持し、再配布時にはソースの提供方法、二次ライセンスに関する条件を確認してください。[Mozilla の解説](https://www.mozilla.org/en-US/MPL/2.0/FAQ/)も参照できます。

## 図案と名称

飛脚や文房具などのアイコンは [Android の描画データ](client/res/drawable/)です。待ち画面の挿絵は画像生成 AI を利用して本作向けに制作しました。[制作記録](client/illustrations.md)も公開します。素材には著作権が成立し許諾できる範囲で本体と同じライセンスを適用します。Signal の公式ロゴや日本郵便の郵便マーク、実物の切手画像は使っていません。[ブランド指針](https://signal.org/brand/)・[商標表示](https://signal.org/brand/trademarks/)も参照してください。

## 再配布について

この公開物には APK、JAR、共有ライブラリを含めていません。バイナリを再配布する場合は対応する完全なソースの提供、変更の表示、各依存物のライセンスや著作権表示を確認してください。特に上記の未確認箇所と、NDK の libc++、BoringSSL、暗号ライブラリに同梱されたコードなどの条件を個別に確認する必要があります。収録した表示だけでバイナリの再配布条件がすべて満たされるという保証はありません。改変版をネットワーク経由で利用者に提供する場合は AGPL 第 13 条の適用も確認してください。
