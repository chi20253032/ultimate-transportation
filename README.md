# ULTIMATE TRANSPORTATION

**エンティティを一切使わない、Minecraft 統合交通 Mod（Java Edition / Fabric）**

鉄道・道路・航空・水上を1つのシステムに統合した交通 Mod です。最大の特徴は **Minecraft のエンティティを完全に使わない** こと。車両はすべてサーバー側の「データ」として存在し、物理はカテゴリごとに専用ロジックで計算、描画はクライアントの独自レンダラーが行います。バニラの乗り物エンティティ、装甲立て、表示エンティティといった代替手段も一切使いません。

> 状態: Java 版 2.1.0（Minecraft 26.4 用）。確かめたことと、まだ確かめていないことは分けて書いています（下記「既知の制限」）。

---

## 特徴

- **車両15種**: 通勤電車（先頭車・中間車）、新幹線（先頭車・中間車）、展望特急（先頭車・中間車）、路面電車、リニア新幹線（設計最高速度 500 km/h）、自動車、タクシー、バス、貨物トラック、小型飛行機、ヘリコプター、フェリー
- **コマンドなしで遊べる**: 車両はアイテムとして作って置き、片づけられます。17種類のレシピがレシピ本に載ります
- **自分で敷ける線路**: 点を右クリックしていくだけで、なめらかなカーブと坂の線路が敷けます。環状線と支線も。枕木、砂利、高架橋、架線も自動。信号・発車ボード・ホームドア・自動運転がそのまま働きます
- **踏切と信号機**: 列車が近づくと遮断機が下りて鐘が鳴ります。信号機は近くのものどうしで交互に変わり、自動運転の車はどちらも守ります
- **夜の明かりと車内の案内**: 暗くなると車内と窓と前照灯がつき、電車は次の駅を知らせます
- **ネザーとエンド**: 車に乗ったままポータルを通れます
- **塗装と行先表示**: 13色または好きな色に塗れて、電車とバスの行先表示に文字を書けます
- **鉄道インフラ**: 信号（閉塞制御）、駅の発車ボード（実車両連動・遅延表示）、複数列車の同時自動運転（退避・譲り・折り返し）、駅構造物の自動建築とホームドア連動
- **道路システム**: 道路/駐車・充電ブロック、EV バッテリーと充電、車両キーと施錠、駐車アシスト
- **自動運転**: 車は目的地（構造物・座標・駐車スポット）まで経路計算して自動走行。途中で抜けても、入り直すと同じ座席から続きを走ります。タクシーは呼ぶ→行き先選択→発進、降車後は自動で帰還
- **スマートフォン**: タクシー配車、車両管理（呼び寄せ/施錠/収納）、お知らせ、プレイヤー間メッセージ、ブラウザ（Web 版＋テキストブラウザ）、管理アプリ
- **カーナビ**: 目的地選択、経路案内（旋回予告・実測速度ベースの到着予測・お気に入り/履歴）
- **車内収納（チェスト）**: 乗車中に C キーで開く27スロットの車両専用ストレージ。スマホからも開けます
- **描画まわり**: 部位別マテリアルによる車両表現、FSR 1 アップスケーリング（本物）、独自フレーム生成（カメラ再投影方式）、Vulkan レイトレーシング経路（対応 GPU 向け、検出とフォールバック実装済み）
- **困ったときの救済**: 埋まった車両の自動復旧（最終手段はテレポート）、自動運転テレポートモード（`/ut tpmode`、既定 OFF）
- **サウンド**: カテゴリ別の走行音、ドア音、発車/到着チャイム（すべて自作音源）
- **OreUI 風 UI**（任意・既定 OFF）と **Web UI**（HTML/CSS/JS によるスマホ・ナビ画面。通常 UI への自動フォールバック付き）

姉妹実装として **Bedrock 版**（ビヘイビア/リソースパック＋Script API、パック 2.2.0）と **Horizon 版**（Rust、ソースのみ配布）もあります。新機能のうち移したものと移せないものは `bedrock/PARITY.md` と `horizon/PARITY.md` にあります。どちらも実機動作は未検証です（下記「既知の制限」）。

> 1.0.0 からの変更は [CHANGELOG.md](CHANGELOG.md) にまとめています。1.0.0 で作ったワールドの車両や設定は、2.0.0 以降で最初に開いたときに引き継がれます。念のため、先にワールドのコピーを取ってください。

## 動作環境（Java 版）

| 項目 | 要件 |
|---|---|
| Minecraft | **26.4** |
| Fabric Loader | 0.20.1 以上 |
| Fabric API | 0.169.4+26.4（検証で使用） |
| Java | 25 |

任意:

- **Web UI**: 優先順位は Rinku → MCEF → 内蔵エンジンです。内蔵 JCEF エンジン（初回のみ約150MBをダウンロード）は、Rinku と MCEF がどちらも無い環境で `/utweb builtin` を実行したときだけ起動します。状態確認は `/utweb status`。どのバックエンドも使えない環境では通常 UI で動きます。
- **Sodium / Iris**: 1.21.11 では共存を確認していましたが、26.4 用のものとはまだ試していません。

## インストール

1. Fabric Loader（26.4 用）と Fabric API を導入します。
2. 本 Mod の JAR を `mods/` フォルダに入れます。
3. ゲームを起動し、ワールドに入ります（シングルプレイ/専用サーバー両対応）。
4. Web UI を使う場合、初回だけエンジンのダウンロード（約150MB）が走ります。終わるまでは通常 UI が表示されます。

## 基本的な使い方

- 車両を出す: 車両のアイテムを持って右クリック。または `/ut spawn city_car`（`ut:` 付きでも可）。一覧は `/ut list`
- 乗る: 車両を右クリック（1回目でドア、2回目で座席）または `/ut board`。降りる: **V** キー
- スマホ: `/ut phone` で受け取り、手に持って右クリック。タクシー配車・車両管理・メッセージ等
- タクシー: スマホで呼ぶ→到着したら乗る→スマホで行き先を選ぶ→**H** キー0.5秒長押しで発進
- カーナビ: 道路車両の運転席で **N** キー
- 車内収納: 乗車中または車両の近くで **C** キー
- 線路を敷く: `/ut line tool` で「線路づくり」を受け取り、通したい所を順に右クリック（しゃがんで右クリックすると、そこが駅になる）。最初の点は自動で駅になります。空に向けて右クリックすると完成。もう一度空に向けて右クリックすると路線の画面が開き、電車を走らせたり、駅の名前や色を変えたりできます
- 踏切と信号機: クリエイティブの「ULTIMATE TRANSPORTATION」タブから取り、置きたい所を右クリック。しゃがんで右クリックで外せます
- 塗装と行先: 車両に乗って **G** キーの画面、または `/ut paint 青`、`/ut sign 動物園 ゆき`
- 速度の表示: 乗っている間、右下に速度・行き先・電池・高さが出ます（設定画面で消せます）
- ヘリコプター: **スペース** で上昇、**Ctrl（ダッシュ）** で下降。離すとその高さで止まります

### キー操作（乗車中・既定値、設定で変更可能）

| キー | 動作 |
|---|---|
| W / A / S / D | 加速 / 左旋回 / ブレーキ / 右旋回（車と船は、止まってからも S を押し続けるとバックする） |
| G | 操作画面 |
| J | 警笛（車・電車・船で音がちがう） |
| O | ドア開閉 |
| K | ライト |
| R | 車内で立つ/座る |
| X（0.5秒長押し） | 自動運転を停止 |
| V | 降車 |
| B | 駐車アシスト |
| H（0.5秒長押し） | タクシー発進 |
| N | カーナビ |
| U | 埋まった車両を復旧 |
| C | 車両の収納を開く |
| F7 | レイトレーシング切替 |
| F8 | ラスタ描画強化の切替 |
| F9 | FSR アップスケーリング切替 |
| F10 | UT フレーム生成切替 |

主要コマンド: `/ut help`、`/ut spawn`、`/ut list`、`/ut drive`（車の自動運転）、`/ut taxi`、`/ut infra`（鉄道インフラ）、`/ut remove`、`/ut admin`、`/ut tpmode`、`/utgfx`（描画設定）、`/utrt`（RT 状態）、`/utoreui`（OreUI 切替）。詳しい操作は `docs/MANUAL.md` を参照してください。

## 既知の制限（正直なリスト）

検証記録の詳細は `reports/TESTS.md` と `docs/LIMITATIONS.md` にあります。要点:

- **Web UI（CEF）の実描画は開発環境では未検証**です。通常 UI へのフォールバック動作のみ確認済みです。
- **レイトレーシングの実描画は RTX 実機で未検証**です。対応 GPU の検出と、無い場合の通常描画へのフォールバックは確認済みです。DLSS は NVIDIA の非公開 SDK を同梱できないため未対応です。
- **FSR / フレーム生成の、実際のグラフィックボードでの FPS と見た目は未検証**です（26.4 のゲーム内で Vulkan のソフトウェア描画により、FSR が 755×425 を 1280×720 に拡大し、フレーム生成が中間の絵を作ることまでは確認済み）。フレーム生成は動く物体にゴーストが出ることがあります（方式上の限界）。
- 2人でのマルチプレイ（同じ車への同乗、抜けて戻る、線路と信号の同期）は、専用サーバーと本物のクライアント2つで自動試験しています。3人以上は未検証です。
- リニアの 500 km/h は設計値です。開発環境での実測最高は 109.3 m/s でした（tick 性能の制約）。
- Bedrock 版は実機・Realms 未検証（ロジックテスト 430 件合格まで）。Horizon 版はソースのみで実機未検証、実クライアントへそのまま読み込む形ではありません。

## ライセンス

MIT License（`java/LICENSE`）。サードパーティの帰属表示は JAR 内の `assets/ultimate_transportation/html/THIRD-PARTY-NOTICES.txt` にまとめています（@react-facet / React / AMD FidelityFX FSR 1 / jcefmaven / JCEF / JOGL・GlueGen / Apache Commons Compress 等）。

## ドキュメント

- 操作説明書: `docs/MANUAL.md`
- 既知の制限: `docs/LIMITATIONS.md`
- 変更履歴: `CHANGELOG.md`
- 公開準備（説明文ドラフト・チェックリスト）: `release-prep/`

---

## English summary

**ULTIMATE TRANSPORTATION** is a Minecraft (Java Edition / Fabric) transport mod that integrates rail, road, air and water vehicles — **without using a single game entity**. Vehicles exist purely as server-side data, physics is computed per category, and a custom client renderer draws them.

Features include 15 vehicle types (trains with consists, shinkansen, a panorama express, tram, maglev, cars, a taxi service, bus, truck, plane, helicopter, ferry), tracks you lay yourself by clicking points (smooth curves, slopes, viaducts, overhead wire), block signalling and live departure boards on them, level crossings and traffic lights that self-driving cars obey, paint and lettered destination signs, road autopilot that carries on after you rejoin, a smartphone, car navigation, in-vehicle storage, FSR 1 upscaling and an original camera-reprojection frame generator.

Requirements: Minecraft 26.4, Fabric Loader ≥ 0.20.1, Fabric API, Java 25. Sibling Bedrock (2.2.0) and Rust/Horizon (source-only) implementations exist.

Honest limitations: CEF-based Web UI rendering and real-hardware ray tracing have not been verified on real hardware yet (graceful fallbacks are verified); the maglev's 500 km/h is a design figure; Bedrock/Horizon builds are unverified on real devices. See `docs/LIMITATIONS.md` for the full list. Licensed under MIT.
