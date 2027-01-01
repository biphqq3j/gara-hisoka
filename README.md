# ひそか

「ひそか」という名前は、日本の近代郵便制度の礎を築いた[前島密（まえじま ひそか）](https://www.ndl.go.jp/portrait/datas/327/)に由来します。

京セラ TORQUE X01（KYF33）の十字キーで使える、Signalメッセージングサービス向けの非公式クライアントです。Android 5.1.1 上で、必要なときにアプリを開いて一対一のメッセージを送受信します。

（Signalは [Signal Technology Foundation](https://signalfoundation.org/ja/)の商標または登録商標です）

> **Signal の公式アプリではありません。Signal の公式認証・公認・承認・推奨を受けていません。** Signal Technology Foundation および Signal Messenger, LLC とは提携していません。
>
> **[Signal 利用規約](https://signal.org/legal/)や適用法令への適合の確認を含め、導入・登録・利用はすべて自己責任で行ってください。** このソースのライセンスはサービスへのアクセスを許諾するものではありません。試作段階で、動作や安全性、履歴の保持、今後の接続は保証できません。

![私書箱で受け取る書生と窓口の職員](client/res/drawable-nodpi/scene_receive.jpg)

## 使える機能と制限

- メイン端末としての手動登録、テキストと画像の送受信、送信済み・受信箱の閲覧。私書箱で新着を手動受信し、万年筆で新規作成します。送信結果が不明な場合は自動再送しません。
- 電話帳の番号照合、プロフィール編集、QR コードによる別端末のリンク、相手ごとの安全番号の照合と CSV 出力。十字キーの左上にある電話帳キー（F1）でメニューを開けます。
- 十字キーの上下で移動、中央で選択、クリアで戻ります。日本語の変換確定と送信操作は別です。通信中は自動消灯を抑え、アプリを離れると処理を中止します。
- 常時受信、プッシュ通知、通話、グループ、消えるメッセージの表示、履歴移行には対応していません。実際の通信結果、他端末との互換性、写真の転送、カメラでの読み取りは環境に依存します。

## 登録前に

**同じ電話番号の再登録で、[従来のメイン端末がオフラインになります](https://support.signal.org/hc/ja/articles/360007320451)。** 既存の別アプリから登録や履歴は引き継ぎません。[PIN だけで履歴は復元できません](https://support.signal.org/hc/ja/articles/360007059792)。登録ロックの解除や PIN 入力、プッシュ認証には対応していません。

暗号化データベースとその鍵は同じアプリの専用領域にあります。端末の侵害や紛失に対する安全性には限界があります。安全番号の確認印は端末内の記録です。電話帳の照合は対象者のプライバシーに配慮して実行してください。**書き出した CSV は平文**です。元の画像には撮影場所などの情報が残る場合があります。問い合わせや不具合報告には会話、電話番号、認証情報、QR コード、署名鍵やログ全文を添付しないでください。

## ソースからビルドする

本リポジトリはソースとビルド手順を公開しています。APK、署名鍵、取得したライブラリの本体は含みません。

| 種類 | アプリ ID | 権限 | ローカル出力先 |
| --- | --- | --- | --- |
| ひそか | `com.github.biphqq3j.gara_hisoka` | インターネット、電話帳の読み取り、カメラ | `build/KYF33-text-primary.apk` |

1. macOS に Git、Xcode Command Line Tools、Android Studio、Rust（rustup）、Python 3.9 以降を用意します。Android Studio の SDK Manager で SDK Platform、Build-Tools、Platform-Tools、NDK を用意し、各ライセンスを確認してください。標準以外の場所では `ANDROID_HOME` と `JAVA_HOME` を設定します。
2. 検証環境は Apple Silicon、JBR 25、SDK Platform 37.0、Build-Tools 36.0.0、NDK **30.0.16248370**、Rust 1.101.0、cargo-ndk 4.1.2、protoc 37.1 です。対象端末は最小 API 22、32 ビット ARM（armeabi-v7a）のみです。
3. 初回は依存関係を取得するのでネット接続が必要です。リポジトリのルートで順に実行します。

```bash
brew install protobuf cmake ninja
rustup target add armv7-linux-androideabi
cargo install cargo-ndk --version 4.1.2 --locked
bash scripts/prepare-client.sh
bash scripts/test-native.sh
bash scripts/test-menu.sh
bash scripts/client.sh primary
bash scripts/verify.sh
```

ビルド時に種類別のローカル署名鍵を作ります。更新には同じ ID と署名が必要です。`build/` を消去する前に鍵とパスワードを安全に保管し、共有しないでください。ビルドだけで端末への導入やアカウント登録は行われません。

`test-native.sh` は Rust と JNI、保存・画像・登録応答・CSV などの模擬試験、`test-menu.sh` はキー操作の試験です。`verify.sh` は通信版 APK の ID、権限、API 22 での v1 署名、ABI、共有ライブラリの参照、JNI と収録文書を検査します。実サービスとの送受信試験は含みません。

## ライセンスと帰属

**GNU Affero General Public License version 3 only（SPDX: `AGPL-3.0-only`）** を適用します。[ライセンス全文](LICENSE)の条件に従い、使用・改変・再配布できます。法令で認められる範囲で無保証です。上記の利用上の注意は、このライセンスに追加の制限を課すものではありません。

Signal が開発した [libsignal](https://github.com/signalapp/libsignal) のコードと、[Presage](https://github.com/whisperfish/presage) などを利用しています。第三者の各著作物にはそれぞれの条件が適用されます。[著作権・商標と変更履歴](NOTICE)、[依存関係と再配布時の注意](THIRD_PARTY.md)、[Rust の依存一覧](DEPENDENCIES.md)、[挿絵の制作記録](client/illustrations.md) を参照してください。名称は対応機種・接続先・出典を示すために用いています。
