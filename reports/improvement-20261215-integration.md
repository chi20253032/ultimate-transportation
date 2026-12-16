# ULTIMATE TRANSPORTATION 改善セッション 統合報告（2026-12-15 夜）

担当: 統合ワーカー。並行6ワーカー（項目1+5 / 2 / 3 / 4 / 6 / 7+8）の成果を実ツリー `~/workspace/ultimate-transportation/` で統合検証した。GitHub への push はしていない。エンティティ完全不使用を絶対条件として監査した。

## 1. 統合ビルド（実ツリー）

- コマンド: `java/manual-build.sh`（`UT_BUILD_WORK` はワークスペース内 `.utbuild-integration` に設定し、終了後に削除。/tmp 512MB tmpfs は使っていない）
- JDK: システム JDK は VM 再起動で消えていたため `~/tools/jdk21`（Temurin 21.0.13.1+2）を使用
- **Python 代用（正直な申告）**: 本環境の python3.12 は標準ライブラリ欠落（`json` モジュールなし、minimal パッケージのみ）でスクリプトが即失敗した。apt 取得も 404 で不可。そこでスクリプト内の python3 呼び出し3箇所（バージョンマニフェスト取得 / client URL 抽出 / ライブラリ一括ダウンロード）だけを実装した bun 製シムを PATH 先頭に置いて実行した。**`manual-build.sh` 自体は無改変**。シムは統合後に削除済み。
- 結果: **成功（exit 0）**。javac **217 クラス**、エラー・警告 0 件
- 成果物: `java/build/libs/ultimate-transportation-1.0.0.jar` **12,780,503 bytes**、324 エントリ（うち .class 217）、sha256 `c7508e39ec0f715a2e05ef80ebf3648ddf5110baedf9c99eed38c579c9b284c4`
- JAR 内に `dev/ut/infra/ObstacleStopLogic.class`、`dev/ut/phone/TaxiService.class`（+内部クラス2件）、`fabric.mod.json` の存在を確認
- 既存 JAR（13:00 ビルド）より新しいソースは `TaxiService.java` 1件のみだったため、本ビルドがタクシー修正を含む初の実ツリー統合ビルド
- Gradle ビルドは試行していない（従来どおり未検証。デーモン通信が成立しない既知問題のため）

## 2. 統合時のコード修正

**0 件**。タクシー担当が懸念した「旧 InfraManager シグネチャのワークアラウンド」は実ツリーでは不整合を起こさず、署名ミスマッチは発生しなかった。

## 3. テスト実行（統合時に再実行したもの）

| テスト | 結果 | 備考 |
|---|---|---|
| ObstacleStopTest ハーネス | **17/17 合格**（0 failures） | 制動 59.70 m（12 m/s から）、最終間隔 1.51〜3.30 m、重なりなし。ワーカー報告値と一致 |
| Rust `cargo test --workspace` | **121/121 合格** | ut-core 106 + adapter 10 + render 5。項目5のテスト追加後の数 |
| Bedrock ロジックテスト | **276/276 合格**（`ALL CHECKS PASSED`, exit 0） | Node 不在のため **bun で代用**（申告） |

ワーカー側で実施済み（統合時は再実行せず、報告を引用）:

- 項目1+5: 全方向 380.1 m（修正前 0.0 m）、リニア 95.4 秒・7,700.8 m で 138.9 m/s 到達（シミュレーション）
- 項目3 SNS/収納: 実専用サーバー＋プロトコルクライアント2台、24/24、再起動3回跨ぎで保持（コード変更なし）
- 項目4 コックピット: ヘッドレス撮影で計器判読確認（`screenshots/improve-20261215-cockpit-panel-readable.png`、62,004 bytes、実在確認済み）
- 項目6 タクシー: プロトコル E2E、配車 60.1 m→迎車 23.9 秒・最終 1.08 m、乗車 97.6 m/12.5 秒
- 項目7+8: `.mcaddon` バイト同一、RT 自己テスト covered 0/256,000 px（llvmpipe）

## 4. エンティティ監査

対象: Java `java/src`（128ファイル、32,676行）、Bedrock パック（JS 1ファイル＋JSON）、Horizon Rust（28ファイル、target 除外）。

生成パターンのヒット数（java / bedrock / horizon）:

| パターン | Java | Bedrock | Horizon |
|---|---|---|---|
| spawnEntity | 0 | 1（コメント内のみ） | 0 |
| EntityType | 0 | 0 | 0 |
| ArmorStand | 0 | 0 | 0 |
| ItemDisplay / BlockDisplay / TextDisplay / DisplayEntity | 0 | 0 | 0 |
| createEntity / addEntity | 0 | 0 | 0 |

分類:

- Bedrock の spawnEntity 1件は `main.js:5` のコメント「spawnEntity, and the pack defines no custom entities」— 実コードではない。Bedrock にエンティティ定義ディレクトリ・`*.entity.json` は 0 件。
- Java の entity 系 import は、プレイヤー参照（`PlayerEntity`/`ServerPlayerEntity`）、座席追従用の `EntityPosition`（値オブジェクト）、看板の `SignBlockEntity`、描画 mixin（`PlayerEntityRenderer` 等）のみ。車両生成 `VehicleManager.spawn()` は `new VehicleState(...)` をマップに入れるだけのデータ生成で、ワールドへのエンティティ追加は無い。
- 障害物停止のプレイヤー走査は `server.getPlayerManager().getPlayerList()` 経由で、`getEntities` 系の走査も生成も無い。
- Horizon の "entity" 言及15件は全てコメント（「NOT a game entity」等）。

**結論: エンティティ生成の実コード使用は全環境で 0 件。絶対条件を満たす。**

## 5. ドキュメント更新

- `docs/LIMITATIONS.md`: 末尾に「改善セッション（2026-12-15）の追記」を追加。検証済み（実測数値付き）と未検証を分離して記載。
- `CHANGELOG.md`: 先頭に「改善セッション（2026-12-15、未リリース）」節を追加（追加/修正/検証）。

## 6. 残る未検証（正直な一覧）

- Web UI / RTX / FSR・フレーム生成の実描画・実 FPS（GPU なし。llvmpipe RT は 0/256,000 px で描画成立とは言えない）
- Bedrock 実機・Realms、Horizon 実機（ロジックテストとパッケージングまで）
- 自動運転障害物停止の実ワールド目視確認（ハーネスとコンパイルまで）
- 実ゲーム内でのリニア 138.9 m/s 到達（物理モデル計算まで。制動距離も未実測）
- コックピット下段・外側ゲージの判読（撮影角度の制約）
- Gradle ビルド（手動パイプラインで代替）
- 長時間稼働・大量車両の負荷テスト（従来どおり未実施）

## 7. 後片付け

- `.utbuild-integration`（ビルド作業領域）、`.integration-bin`（python3 シム）、`.integration-test-classes` を削除した。
- GitHub への push・コミットはしていない（リポジトリはコミット0件のまま、変更は作業ツリー上のみ）。
