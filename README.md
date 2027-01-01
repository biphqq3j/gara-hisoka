# ひそか

京セラ TORQUE X01（KYF33）向けに開発した、Signal メッセージングサービス用の非公式 Android クライアントです。人がアイデアや意図を説明し、アプリの設計と実装は Codex が行いました。ほかの機種への対応は想定していません。

本アプリは [AGPL-3.0-only](LICENSE) で公開しています。技術に詳しい方によるレビューや、他の AI ツールを活用した分析・改善も歓迎します。

> **Signal の公式アプリではありません。Signal の公式認証・公認・承認・推奨を受けていません。** Signal Technology Foundation および Signal Messenger, LLC とは提携していません。
>
> **[Signal 利用規約](https://signal.org/legal/)や適用法令への適合の確認を含め、導入・登録・利用はすべて自己責任で行ってください。** このソースのライセンスはサービスへのアクセスを許諾するものではありません。試作段階で、動作や安全性、履歴の保持、今後の接続は保証できません。

## 名前の由来

「ひそか」という名前は、日本の近代郵便制度の礎を築いた[前島密（まえじま ひそか）](https://www.ndl.go.jp/portrait/datas/327/)に由来します。

![私書箱で受け取る書生と窓口の職員](client/res/drawable-nodpi/scene_receive.jpg)

## 機能・特徴

### できること

* KYF33（Android 5.1.1）をメイン端末として登録できます。
* 一対一のテキストと画像を送信し、手動で新着を受信できます。
* 電話帳の電話番号を照合して連絡先を同期できます。
* 自分のプロフィールや写真を編集できます。
* QR コードで別端末をリンクできます。
* 相手ごとに安全番号を照合し、メッセージ履歴を CSV で出力できます。
* バックグラウンド通信を行わないので電池をあまり消費しません。ガラケーの電池持ちの良さをそのまま維持できます。

十字キーの上下で移動し、中央で選択、クリアで戻ります。十字キー左上の電話帳キー（F1）でメニューを開けます。送信結果が不明な場合は自動再送しません。

### できないこと

* バックグラウンドでの常時受信やプッシュ通知には対応していません。
* 通話やグループチャットには対応していません。
* 消えるメッセージは送受信できません。
* 他端末からの履歴移行には対応していません。

KYF33 以外では動作を確認していません。画像の送受信やカメラを使った端末リンクなど、実際のサービスとの動作確認が済んでいない機能もあります。

## 登録前に

**同じ電話番号の再登録で、[従来のメイン端末がオフラインになります](https://support.signal.org/hc/ja/articles/360007320451)。** 既存の別アプリから登録や履歴は引き継ぎません。[PIN だけで履歴は復元できません](https://support.signal.org/hc/ja/articles/360007059792)。登録ロックの解除や PIN 入力、プッシュ認証には対応していません。

暗号化データベースとその鍵は同じアプリの専用領域にあります。端末の侵害や紛失に対する安全性には限界があります。安全番号の確認印は端末内の記録です。電話帳の照合は対象者のプライバシーに配慮して実行してください。**書き出した CSV は平文**です。元の画像には撮影場所などの情報が残る場合があります。問い合わせや不具合報告には会話、電話番号、認証情報、QR コード、署名鍵やログ全文を添付しないでください。

## ソースからビルドする

本リポジトリはソースとビルド手順を公開しています。APK、署名鍵、取得したライブラリの本体は含みません。

| 種類 | アプリ ID | 権限 | ローカル出力先 |
| --- | --- | --- | --- |
| ひそか | `com.github.biphqq3j.gara_hisoka` | インターネット、電話帳の読み取り、カメラ | `build/KYF33-text-primary.apk` |

### 1. 開発環境を用意する

お使いの PC に合わせて進めてください。どの環境でも最小 API 22、32 ビット ARM（`armeabi-v7a`）の APK を作成します。

| PC | 準備する環境 | KYF33 にインストールする場所 |
| --- | --- | --- |
| macOS | macOS | Mac のターミナル |
| Linux（x86_64） | Ubuntu 24.04 LTS の例を掲載 | Linux のターミナル |
| Windows 11（x64） | WSL 2 を導入し、Ubuntu の手順へ進む | Windows の PowerShell |

ビルドと検査を実施したのは macOS（Apple Silicon、JBR 25、SDK Platform 37.0、Build-Tools 36.0.0、NDK 30.0.16248370、Rust 1.101.0、cargo-ndk 4.1.2、protoc 37.1）です。Linux と Windows でのビルド・実機導入は未検証です。

#### macOS

Git、Xcode Command Line Tools、[Android Studio](https://developer.android.com/studio?hl=ja)、[Homebrew](https://brew.sh/ja/) を用意します。Android Studio の SDK Manager で SDK Platform 36、Build-Tools 36.0.0、Platform-Tools、NDK (Side by side) **30.0.16248370** を選びます。細かい版は「Show Package Details」で表示できます。

```bash
brew install protobuf cmake ninja python
export ANDROID_HOME="$HOME/Library/Android/sdk"
```

標準の場所にある Android Studio の JDK は自動で検出されます。SDK や JDK の場所を変更した場合は `ANDROID_HOME` と `JAVA_HOME` を合わせてください。macOS の準備ができたら「2. 共通のビルド手順」へ進みます。

#### Windows 11（x64）での WSL 2 の準備

[WSL 2](https://learn.microsoft.com/ja-jp/windows/wsl/install) の Ubuntu でビルドし、Windows 側の ADB でインストールします。初回は管理者権限の PowerShell で次を実行し、必要に応じて再起動します。

```powershell
wsl --install -d Ubuntu-24.04
```

Ubuntu を開いてユーザー名とパスワードを設定します。既に導入済みなら PowerShell で `wsl -l -v` を実行し、Ubuntu の VERSION が 2 であることを確認してください。以降、ビルド完了までは **Ubuntu のターミナル**を使い、ソースと Linux 版 SDK は [Ubuntu 側のホーム](https://learn.microsoft.com/ja-jp/windows/wsl/filesystems)に置きます。

#### Linux と WSL 2 共通の Ubuntu の準備

Ubuntu 24.04 LTS（x86_64）の例です。JDK と、Rust から利用するネイティブライブラリのビルドに必要なツールを入れます。

```bash
sudo apt update
sudo apt install git curl ca-certificates build-essential clang libclang-dev \
  cmake ninja-build pkg-config libssl-dev protobuf-compiler libprotobuf-dev \
  openjdk-21-jdk python3 perl libdigest-sha-perl openssl zip unzip
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME="$HOME/Android/Sdk"
```

[Android 公式配布ページ](https://developer.android.com/studio#command-tools)の「Command line tools only」から **Linux 版**をダウンロードし、Ubuntu のホームに `android-tools.zip` という名前で置きます。WSL では Ubuntu で `cd ~` の後に `explorer.exe .` を実行すると、コピー先が開きます。

次は SDK を新規に用意する例です。既に [sdkmanager](https://developer.android.com/tools/sdkmanager?hl=ja) がある場合は展開と移動を省き、SDK の場所を合わせてください。ライセンスの内容は各自で確認して同意してください。

```bash
mkdir -p "$ANDROID_HOME/cmdline-tools"
unzip "$HOME/android-tools.zip" -d "$ANDROID_HOME/cmdline-tools"
mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$ANDROID_HOME" \
  "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;30.0.16248370"
```

### 2. 共通のビルド手順

macOS、Linux、WSL 2 のいずれも [rustup](https://rust-lang.org/ja/tools/install/) で Rust の安定版を用意します。新しいターミナルでは上記の環境変数を再設定してください。初回の依存取得にはネット接続が必要です。既にソースがある場合はそのディレクトリで `rustup target add` から実行します。各コマンドが成功してから次へ進んでください。

```bash
cd ~
git clone https://github.com/biphqq3j/gara-hisoka.git
cd gara-hisoka
rustup target add armv7-linux-androideabi
cargo install cargo-ndk --version 4.1.2 --locked
bash scripts/prepare-client.sh
bash scripts/test-native.sh
bash scripts/test-menu.sh
bash scripts/client.sh primary
bash scripts/verify.sh
```

`test-native.sh` は Rust と JNI、保存・画像・登録応答・CSV などの模擬試験、`test-menu.sh` はキー操作の試験です。`verify.sh` は通信版 APK の ID、権限、API 22 での v1 署名、ABI、共有ライブラリの参照、JNI と収録文書を検査します。実サービスとの送受信試験は含みません。

初回のビルドで署名鍵 `build/text-primary.p12` とパスワードファイル `build/text-primary.p12.pass` が作られます。更新には同じアプリ ID と署名が必要です。両ファイルを安全に保管し、共有しないでください。ビルドだけで端末への導入やアカウント登録は行われません。

### 3. KYF33 にインストールする

[USB デバッグを有効にして](https://developer.android.com/studio/run/device?hl=ja) KYF33 だけをデータ通信対応の USB ケーブルで接続し、端末で自分の PC からの接続を許可します。機種が `KYF33`、API が `22`、対応 ABI に `armeabi-v7a` があることを確認してからインストールしてください。

#### macOS・Linux からのインストール

Ubuntu で USB へのアクセス権がない場合は `sudo apt install android-sdk-platform-tools-common` で udev ルールを導入し、必要に応じて `sudo usermod -aG plugdev "$USER"` を実行してログインし直します。

リポジトリのルートで `bash scripts/device.sh` を実行して接続先を確認し、上記の機種・API・ABI が一致したら実行します。

```bash
"$ANDROID_HOME/platform-tools/adb" -d install build/KYF33-text-primary.apk
```

#### Windows からのインストール

[Windows 版 Platform-Tools](https://developer.android.com/tools/releases/platform-tools?hl=ja) を Windows 側に展開します。必要に応じて [USB ドライバ](https://developer.android.com/studio/run/oem-usb?hl=ja)も導入してください。Ubuntu のリポジトリ直下で `cd build && explorer.exe .` を実行し、**KYF33-text-primary.apk だけ**を `adb.exe` と同じフォルダにコピーします。そのフォルダで Windows の PowerShell を開きます。

```powershell
.\adb.exe -d shell getprop ro.product.model
.\adb.exe -d shell getprop ro.build.version.sdk
.\adb.exe -d shell getprop ro.product.cpu.abilist
```

機種・API・ABI が一致したら、同じ PowerShell で実行します。

```powershell
.\adb.exe -d install .\KYF33-text-primary.apk
```

#### 導入の確認と更新

`Success` が出れば導入完了です。同じ署名で更新する場合のみ、上記の `install` を `install -r` に変更します。署名の不一致で失敗した場合は、**既存アプリを削除せず**、元の署名鍵を確認してください。別の ID で導入済みのアプリから登録や履歴は移りません。

## ライセンスと帰属

**GNU Affero General Public License version 3 only（SPDX: `AGPL-3.0-only`）** を適用します。[ライセンス全文](LICENSE)の条件に従い、使用・改変・再配布できます。法令で認められる範囲で無保証です。上記の利用上の注意は、このライセンスに追加の制限を課すものではありません。

Signal が開発した [libsignal](https://github.com/signalapp/libsignal) のコードと、[Presage](https://github.com/whisperfish/presage) などを利用しています。第三者の各著作物にはそれぞれの条件が適用されます。[著作権・商標と変更履歴](NOTICE)、[依存関係と再配布時の注意](THIRD_PARTY.md)、[Rust の依存一覧](DEPENDENCIES.md)、[挿絵の制作記録](client/illustrations.md) を参照してください。名称は対応機種・接続先・出典を示すために用いています。

Signalは [Signal Technology Foundation](https://signalfoundation.org/ja/)の商標または登録商標です。その他の会社名、機種名等は各社の商標または登録商標です。
