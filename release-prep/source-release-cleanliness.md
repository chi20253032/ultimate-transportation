# ソース公開時のクリーン度メモ（削除はしていない・一覧のみ）

調査日: 2026-11-22。ワークスペース全体は約 8.9GB だが、大半は開発・検証用の生成物。ソースリリース（GitHub 等）に含めるべきでないものを列挙します。**このメモでは何も削除していません。**

## 含めるべきでないもの（開発/検証専用）

| パス | サイズ目安 | 理由 |
|---|---|---|
| `java/client-test/` | 約 7.5GB | 検証用クライアント一式。テストワールドのセーブデータ（region ファイル等）、ダウンロード済みアセット、実行ログを含む。`.gitignore` 済み |
| `java/server-test/` | 約 278MB | 検証用サーバー一式。Mojang の server.jar 等の再配布物を含むため公開不可。`.gitignore` 済み |
| `java/server-test-easy/` `java/server-test-official/` `java/server-test-msg/` | 約 272MB / 156MB / 95MB | 同上（検証バリエーション）。`.gitignore` 済み |
| `java/build/` | 約 13MB | ビルド生成物。`.gitignore` 済み（成果物 JAR はリリース添付として別途配る） |
| `java/rt-tools/` | 約 7.6MB | レイトレーシング開発用ツール類。公開前に中身の再確認を推奨 |
| `horizon/target/` | — | Rust ビルド生成物。`.gitignore` 済み |
| `screenshots/` | 1,495ファイル | 検証スクリーンショット一式。`.gitignore` 済み。ストアページ用には選抜分だけを別途使う（`checklist.md` のスクリーンショット節参照） |
| `~/workspace/ut-session4-shots/`（リポジトリ外） | — | セッション4の BEFORE/AFTER 比較用。旧 JAR の退避コピーを含むのでリポジトリへ入れない |
| ルートの `ultimate-transportation-0.1.0-mc26.3.jar` / `ultimate-transportation.mcaddon` / `ultimate-transportation-horizon-rust.zip` | 約 0.6MB / 27KB / 86KB | 成果物バイナリ。ソースツリーではなくリリース添付として配るのが適切 |
| `reports/ENTITY-AUDIT-raw*.txt` | 小 | 監査の生ログ。公開しても害はないがノイズ。残すなら reports/ ごとでも可 |
| `webui-facet/` | 小 | ナビ画面のビルド用ソース。成果物（バンドル済み JS）は JAR 側に入っている。ソース公開に含めるかは任意（MIT 表記の元なので含める方が親切） |

## JAR 本体の検査結果（セッション4最終 JAR）

対象: `java/build/libs/ultimate-transportation-0.1.0.jar`（12,722,374 バイト / 199 クラス / MD5 `91ca041241361c069ef3dd0d17115910`）

- 含まれるもの: Mod のクラス一式、assets（HTML ページ、シェーダ、サウンド、lang、RT 用 SPIR-V）、`fabric.mod.json`、`LICENSE_ultimate-transportation`、nested jar 6本（lwjgl-vulkan、jcefmaven、jcef-api、jogl-all、gluegen-rt、commons-compress）
- **開発用残留物はなし**: `.java` ソース、テストデータ、ログ、作業ファイルは含まれていない
- 気になる点（軽微）: `dev/ut/client/rt/RtSelfTest.class`（RT の自己診断クラス）が含まれる。害はないが、公開前に「残す/外す」の判断を推奨
- Rinku のクラスは含まれていない（セッション4で内蔵化済み。セッション5のバックエンド変更後は再検査が必要）

## 公開前に置き場所を決めるもの

- ルートに `LICENSE` が無い（`java/LICENSE` のみ存在）。GitHub でライセンス表示させるにはルートへのコピーが必要 → `checklist.md` 参照
- `bedrock/` と `horizon/` の中にライセンスファイルが無い。ソース公開時は各ディレクトリにも MIT のコピーを置くのが望ましい
