# CurseForge 説明文ドラフト（公開時にプロジェクトページへ貼る）

※ ドラフトです。公開はユーザーのアカウントと最終判断で行います。CurseForge は審査があるため、誇大表現を避けた文面にしています。

---

# ULTIMATE TRANSPORTATION

**エンティティ完全不使用の統合交通 Mod（Fabric / Minecraft 1.21.11）**

鉄道・道路・航空・水上を1つの Mod に統合しました。車両はエンティティではなくサーバー側のデータとして管理され、独自レンダラーで描画されます。

## 内容

- 車両11種: 通勤電車（連結対応）、新幹線、路面電車、リニア新幹線、自動車、タクシー、バス、貨物トラック、小型飛行機、フェリー
- 鉄道: 信号（閉塞）、発車ボード、複数列車の自動運転、駅構造物の自動建築、ホームドア連動
- 道路: 自動運転（経路計算）、EV と充電、車両キーと施錠、駐車アシスト
- タクシーサービスとスマートフォン（配車・車両管理・メッセージ・ブラウザ・管理）
- カーナビ、車内収納（チェスト）
- FSR 1 アップスケーリング、独自フレーム生成、レイトレーシング経路（対応 GPU 向け）
- 自作サウンド（走行音・ドア音・チャイム）

## 必要なもの

- Minecraft 1.21.11
- Fabric Loader 0.19.0 以上
- Fabric API
- Java 21

任意: Rinku / MCEF（Web UI 用。無くても内蔵エンジンか通常 UI で動作します）、Sodium（共存確認済み）

## 注意事項（検証範囲について）

- Web UI のブラウザ描画とレイトレーシング描画は、開発環境の制約により実機での確認が完了していません。動作しない環境では自動的に通常の UI / 描画に切り替わる設計で、その切り替わりは確認済みです
- リニア新幹線の最高速度 500 km/h は設計値です（開発環境の実測は約 393 km/h 相当まで）
- 詳細な既知の制限は同梱ドキュメント（docs/LIMITATIONS.md）に記載しています

## ライセンス

MIT License

---

## English (short)

An integrated transport mod for Minecraft 1.21.11 (Fabric) covering rail, road, air and water — built entirely without game entities. Vehicles are server-side data rendered by a custom client renderer.

Includes 11 vehicle types, railway signalling and live departure boards, multi-train autopilot, road autopilot with route planning, a taxi service, an in-game smartphone, car navigation, in-vehicle storage, FSR 1 upscaling, original frame generation, and an optional ray-tracing path.

Requires Fabric Loader ≥ 0.19.0, Fabric API and Java 21. MIT License. Some environment-dependent features (CEF Web UI, ray tracing) are not yet verified on real hardware; verified fallbacks are in place.
