# ULTIMATE TRANSPORTATION — 技術調査 (PHASE 1)

調査日: 2026-11-18 / 調査方法: Web検索（各プロジェクトの公式・準公式情報）

## A. Minecraft Java Edition + Fabric

- **最新安定版は Minecraft 26.3**（2026-09-15 リリース、"Wilderness Bound"）。2026年からバージョン番号は「年.ドロップ」形式（26.1 = 2026-03-24、26.2 = 2026-06-16、26.3 = 2026-09-15）。最後の 1.x 系は 1.21.11（2025-12）。
- **Java要件**: 26.x 系は **Java 25** 必須。1.20.5〜1.21.11 は Java 21。
- **Fabric**: Loader 安定版 0.20.1（2026-10-19）。Fabric API は 26.3 向けに 0.165.0+26.3 前後（2026-10-23 時点）。26.3 ではウィンドウ/入力ライブラリが差し替わり、26.2 向けビルドは読み込めないとの報告あり。
- **本プロジェクトの採用判断**: 開発VMに入る JDK は 21（apt の openjdk-21）。Java 25 が必要になる 26.3 はこのVMではビルド検証できないため、**ターゲットは Minecraft 1.21.11 + Fabric Loader 0.19.x + Fabric API 0.141.x 系（Java 21）** とし、26.3 対応は「Java 25 環境での追随作業」として既知の制限に記録する。設計自体（エンティティ不使用・独自描画）はバージョン非依存に寄せてある。
- エンティティなし描画: Fabric API の `WorldRenderEvents`（クライアント）で頂点バッファへ直接モデル行列描画する方式が標準的。車両状態はサーバー側の独自データ構造 + `PersistentState` で永続化し、カスタムペイロード（Fabric Networking API / 1.20.5+ の CustomPayload）でクライアントへ同期する。

出典:
- https://1up-servers.com/en/blog/minecraft-version-numbers-explained/ （26.3 が最新安定版、Java 25 必須、Fabric loader 0.20.1）
- https://gamingroute.com/best-minecraft-mods/ （Fabric API 0.165.0+26.3、Loader 0.20.1）
- https://space-node.net/blog/how-to-install-fabric-loader-minecraft-2026 （Loader 0.20.1 安定、Java要件の変遷）
- https://www.hostingseekers.com/blog/best-mods-for-minecraft-java/ （26.x の番号体系、Fabric Loader 0.19.5 / API 0.161.0 for 26.3）

## B. Minecraft Bedrock Edition + Script API

- モジュール: `@minecraft/server`（安定版 2.x 系、例 2.3.0。旧 1.15.0 世代も広く使用）、`@minecraft/server-ui`（安定）。安定APIは実験的機能トグル不要で後方互換が維持される。ベータAPIはバージョン間で破壊的変更が多いため**使用しない**。
- **Dynamic Properties**: ワールド/エンティティ/アイテムに永続データを保存可能。文字列は最大 32,767 文字、数値は 64bit float。ビヘイビアパックのヘッダーUUID単位で分離され、ワールドの db に保存される。本プロジェクトでは車両状態JSONをワールドの Dynamic Property に分割保存する。
- **Realms の制約（重要）**:
  - `@minecraft/server-admin` と `@minecraft/server-net` は **Realms では無効**（BDS専用）。本プロジェクトは両モジュールを使わない。
  - スクリプトウォッチドッグの制限（実行時間・メモリ 250MB 等）は Realms では固定で変更不可。毎tick処理は軽量に保つ必要がある。
  - 非同期コマンドは 128/tick が上限。
  - カスタムエンティティ/カスタムレンダラーはアドオンで追加できるが、**本プロジェクトはエンティティ全面禁止のため使用しない**。Bedrock には Java のような自由な独自レンダラー注入APIが公式には無い。
- **Bedrock での現実解（正直な評価）**: エンティティを使わずに「動く車両」を表現する公式手段は、(1) ブロック配置ベース（車両形状をブロックで再構築しながら移動）、(2) パーティクル、に限られる。本プロジェクトは (1) を採用する: 車両はブロック集合として描画され、スクリプトが tick ごとに旧位置を消去し新位置に再配置する。滑らかな移動・回転は Bedrock の公式APIでは実現できず、1ブロック単位のステップ移動になる。これは Java/Horizon 版との明確な品質差であり、制限として明記する。
- パック形式: ビヘイビアーパック + リソースパックを `.mcaddon`（zip）に同梱。min_engine_version は [1,21,80] 以上を想定。

出典:
- https://wiki.bedrock.dev/scripting/script-server （Script API コア、Dynamic Properties の上限、format は Minecraft 1.26.20 前提の記述あり）
- https://deepwiki.com/Bedrock-OSS/bedrock-wiki/5-script-api-documentation （モジュール構成、安定/ベータ、ウォッチドッグ制限は Realms では固定）
- https://jaylydev.github.io/scriptapi-docs/meta/llms.html （Realms では server-admin / server-net が無効）

## C. Minecraft Horizon (Rust Edition)

**実在を確認した。** Meta Horizon とは無関係の、Minecraft Java Edition 26.3 を Rust でゼロから再実装する非公式オープンソースプロジェクト。

- 本家: **github.com/horizon-rust/horizon**（MIT ライセンス、2026-10-03 作成）。バニラワールドを読み込み、オリジナルとの差分テストハーネス 281〜300+ 本で検証。レンダリングは Vulkan/wgpu 系。ランチャーは playhorizon.dev から配布。プレイヤー可視の未実装ギャップが 833 件オープンと正直に公開されている若いプロジェクト。
- MOD API: フォーク **github.com/arismoko/horizon** が型付き MOD API `mod_api`（クレート名 `horizon-mod-api`）を開発中。設計方針: フックは「1モーメント1フック」、NeoForge 26.3 を下限の参考とし、サイド別 `Host` により誤ったサイドの呼び出しがコンパイルエラーになる。同じ Rust MOD がネイティブMODとしても、コンパイラ不要のサンドボックス `mod.wasm` としてもビルド可能。MODマニフェストは `horizon-mod.toml`。レンダリングAPI（インスタンシング描画・保持モデル）のロードマップ Issue #808 がある。ドキュメント: https://arismoko.github.io/horizon/
- 関連: Solenopsisbot/horizon-java（Horizon 向け JVM なし Java MOD ランタイム。`mod_api` をピン留めして利用）、Smelt（Fabric/NeoForge MOD を Horizon 向け Rust に変換するツール、成果物は .hnmod/.hmod）。
- **本プロジェクトの採用判断**: `mod_api` は現在も設計変更中（"one clean break" を宣言している段階）で安定仕様とは言えない。そのため本プロジェクトでは、**輸送シミュレーションコアを Horizon 非依存の独立 Rust クレート `ut-core` として実装**し、Horizon 固有 API への接続は `ut-horizon-adapter` のアダプタ層（`mod_api` の Host/フック形状を模した trait 越し）に分離する。Horizon 実機での動作は**未検証**（このVMに Horizon 本体は無い）。
- **セッション11での再確認（2026-11-19、公式ドキュメント https://arismoko.github.io/horizon/ を再読）**: 接続点の具体像がさらに判明した。(1) コードMODの入口はクレートルートで `mod_api::Hooks` を実装し `#[mod_api::horizon_mod]` を付ける。フックメソッドは `&self` 受け取りで `Send + Sync` が必須（可変状態は内部可変性で保持）。(2) 書き込みは `ServerHost` を取り、レベルアクセスは `LevelHost`（読取）/`LevelRandomHost`/`LevelTicksHost`/`LevelWriteHost` の段階制。フック名は NeoForge 26.3 の命名に追随し、`player_tick_pre/post` 等が実在。(3) フレーム描画は `mod_api` 内の `DrawContext`/`WorldDrawContext` で行い、`world_drawn` フックは描画スレッドで手とHUDの前に走る。生GPUアクセス（インスタンシング含む）は `mod_api` の外のネイティブ専用 `mod_render::render`（`horizon-mod-render`）で、native HEAD mixin で差し替える方式。(4) フック内からの保存は `level.request_save(host)` で次tick開始境界に寄せる。(5) マニフェストの実スキーマはトップレベルの `id`/`name`/`version`/`api = "0.2"` と `[native]`（`game` と Horizon・horizon-mixins の**正確なコミットハッシュ**が必須）または `[wasm]` で、**未知フィールドは拒否される**。従来の雛形（`[mod]`/`[build]` 形式）はこのスキーマに合わないため、セッション11で `horizon-mod.toml` を実スキーマ形状へ書き換えた（コミットピンは梱包時に埋めるプレースホルダ）。詳細な対応表は `ut-horizon-adapter` のモジュールドキュメント（Binding notes）に記録。

出典:
- https://github.com/arismoko/horizon/issues/771 （mod API の現状とロードマップ、26.3 の Rust 再実装フォーク）
- https://catalog.skipci.dev/r/horizon-rust/horizon （horizon-rust/horizon の概要、MIT、wgpu/Vulkan、833 gaps）
- https://www.opensourceprojects.dev/post/horizon-78 （差分テスト、MODシステム、Java MOD jar は動かない）
- https://github.com/Solenopsisbot/horizon-java （horizon-mod-api の利用実例、horizon-mod.toml）

## 共通の調査結論（課題10項目への回答要約）

1. 最新バージョン: Java 26.3 / Bedrock 1.26.x 系 / Horizon は Java 26.3 互換を目標。
2. MOD仕様: 上記 A〜C のとおり。
3. エンティティなし描画: Java = WorldRenderEvents で直接描画。Horizon = mod_api のレンダリングフック（インスタンシング想定）。Bedrock = ブロック再配置のみ（公式の自由描画APIなし）。
4. 複数ブロック車両: 状態は「車両オブジェクト」として一元管理し、描画は環境ごとに変換。Bedrock のみ実ブロックとして配置。
5. 移動・回転: 共通コアで位置 (f64) とヨー角を積分。描画側が補間。
6. 乗車: プレイヤーをエンティティとして車両に「座らせる」のではなく、毎tick プレイヤー位置を座席オフセットへ追従させる独自方式（全環境共通の設計）。
7. 当たり判定: 車両は AABB（OBB近似）を持ち、ワールドブロックとの衝突は環境側アダプタが問い合わせる。
8. マルチ同期: Java = カスタムペイロードで差分配信。Bedrock = スクリプトはサーバー側実行が前提で状態は自動的に権威的。Horizon = コアは単一権威シミュレーションとして設計。
9. セーブ/ロード: Java = PersistentState。Bedrock = Dynamic Properties。Horizon = JSON シリアライズ（コア標準機能）。
10. Realms 制約 / Horizon API / 最適化: 上記のとおり。最適化は LOD・視界外省略・更新頻度削減をコア設計に含める（docs/DESIGN.md）。
