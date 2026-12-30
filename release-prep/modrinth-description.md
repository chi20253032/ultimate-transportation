# Modrinth 説明文ドラフト（公開時にプロジェクトページへ貼る）

※ ドラフトです。公開はユーザーのアカウントと最終判断で行います。バージョンは 1.0.0、リリース種別は Beta（2026-11-22 ユーザー決定）。

---

# ULTIMATE TRANSPORTATION

**エンティティを一切使わない、Minecraft 統合交通 Mod**

鉄道・道路・航空・水上を1つのシステムに統合した Fabric Mod です。車両はすべてサーバー側の「データ」として存在し、物理はカテゴリごとの専用ロジック、描画はクライアントの独自レンダラーが担当します。バニラの乗り物エンティティはもちろん、装甲立てや表示エンティティのような代替手段も使いません。

## 車両（11種）

通勤電車（先頭車/中間車・連結対応）、新幹線、路面電車、リニア新幹線（設計最高速度 500 km/h）、自動車、タクシー、バス、貨物トラック、小型飛行機、フェリー。

## 主な機能

- **鉄道インフラ**: 信号（閉塞制御）、実車両と連動する発車ボード（遅延表示つき）、複数列車の同時自動運転（退避・譲り）、駅構造物の自動建築とホームドア連動
- **道路と自動運転**: 道路/駐車・充電ブロック、EV と充電、車両キーと施錠、駐車アシスト。車は構造物・座標・駐車スポットまで経路計算して自動走行
- **タクシー**: スマホで呼んで、行き先を選んで発進。降りたら自動で帰ります
- **スマートフォン**: タクシー配車、車両管理（呼び寄せ/施錠/収納）、お知らせ、プレイヤー間メッセージ、ブラウザ、管理アプリ
- **カーナビ**: 旋回案内、実測ベースの到着予測、お気に入り/履歴
- **車内収納**: C キーで開く車両専用ストレージ（27スロット）
- **描画**: 部位別マテリアル、FSR 1 アップスケーリング、独自フレーム生成（カメラ再投影方式）、Vulkan レイトレーシング経路（対応 GPU 向け）
- **救済機能**: 埋まった車両の自動復旧、自動運転テレポートモード（任意・既定 OFF）
- **サウンド**: カテゴリ別の走行音、ドア音、発車/到着チャイム（自作音源）

## 動作環境

- Minecraft **1.21.11** / Fabric Loader 0.19.0 以上 / Fabric API / Java 21
- Web UI は Mod 内蔵エンジン（初回のみ約150MBを自動ダウンロード）か、任意で入れる Rinku / MCEF を使用。使えない環境では通常 UI に自動で切り替わります
- Sodium 0.8.14 との共存を確認済み

## 正直な注意点

- Web UI（CEF）の実描画と、レイトレーシングの実描画は、開発環境の制約で実機確認ができていません（フォールバック動作は確認済み）。環境によっては通常描画/UI で動作します
- リニアの 500 km/h は設計値です
- マルチプレイ同期はプロトコルレベルで確認済みですが、グラフィカルな目視確認は未実施です
- 既知の問題の全文は GitHub の `docs/LIMITATIONS.md` を参照してください

## ライセンス

MIT License

---

## English (short)

**ULTIMATE TRANSPORTATION** integrates rail, road, air and water transport in Minecraft — without using a single game entity. Vehicles are pure server-side data with per-category physics and a custom client renderer.

11 vehicle types, railway signalling with live departure boards, multi-train autopilot, road autopilot with route planning, a taxi service, an in-game smartphone (dispatch, vehicle management, messaging, browser), car navigation, in-vehicle storage, FSR 1 upscaling, original frame generation, and an optional Vulkan ray-tracing path.

Requires Minecraft 1.21.11, Fabric Loader ≥ 0.19.0, Fabric API, Java 21. Sodium 0.8.14 coexistence verified. MIT License.

Honest notes: CEF Web UI rendering and real-hardware ray tracing are not yet verified on real hardware (fallbacks are verified); the maglev's 500 km/h is a design figure.
