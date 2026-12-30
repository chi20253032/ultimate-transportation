# Session 4 — Team FSR 報告（FSR1 アップスケーリング + フレーム生成調査 + UTフレーム生成）

担当範囲: `GfxSettings.java`、新規 `client/render/fsr/` パッケージ、新規 mixin 3本、シェーダ5本、`mixins.json` への append-only 追加。
VehicleRenderer.java には一切触れていない。manual-build / サーバーテストは実行していない（統合はインテグレータ担当）。

---

## 1. 実装したもの

### 1.1 AMD FSR 1（EASU + RCAS）— 本物の FSR1 を GLSL ポストシェーダで実装

- AMD 公式ヘッダ `ffx_fsr1.h`（GPUOpen-Effects/FidelityFX-FSR、MIT）を入手し、記憶ではなく実物から移植した。シェーダファイルのヘッダに AMD の著作権・ライセンス文をそのまま収録。
- `shaders/fsr_easu.frag`: FsrEasuF（float パス）の忠実移植。12タップの方向性・輝度解析、dering 用 min/max クランプまで含む。移植上の差分はファイルヘッダに明記:
  - GLSL 330 には textureGather がないため、12タップを texelFetch + クランプで個別取得（タップ相対位置はヘッダの Tap 呼び出し位置から取得）。数学的内容は同一。
  - EASU は上下対称なフィルタなので、タップの y オフセットは GL テクスチャ空間の符号で適用。
  - A ライブラリの近似逆数等は、ゼロ割ガード付きの正確な演算に置換。
- `shaders/fsr_rcas.frag`: FsrRcasF の忠実移植。`FSR_RCAS_DENOISE` はリファレンス既定どおり OFF、`RCAS_LIMIT = 0.25 − 1/16`、`FSR_RCAS_PASSTHROUGH_ALPHA` 有効。シャープネスは AMD サンプルと同じ 0.2 stops（係数 exp2(−0.2)）。hit-min/hit-max リミッタの分母がフラットな黒/白近傍で 0 になり得る問題（リファレンスでも 0×∞ が起こり得る）に対し、符号を保つ微小ガード（≥1e-6）を追加 — これは唯一の意図的な数値的差分で、ヘッダ検証で必要性を確認した（§3）。
- 描画フロー（`FsrRuntime`）: ワールド描画だけを低解像度化する。
  - `FsrGameRendererMixin` が `GameRenderer.renderWorld` の HEAD/RETURN を捕捉。HEAD でスケール済み `SimpleFramebuffer`（"ut_fsr_world"）を用意し、`FsrFramebufferMixin`（`MinecraftClient.getFramebuffer` の RETURN 差し替え）でワールドパスの描画先をそちらへ向ける。
  - RETURN で EASU（スケール済み → ネイティブ中間テクスチャ）→ RCAS（中間 → 本来のメインフレームバッファのカラーアタッチメントへ GL テクスチャ ID 経由で描画）。
  - **GUI/HUD は一切アップスケールされない**: 差し替えが有効なのは renderWorld の中だけであり、GUI はその後ネイティブ解像度で描かれる。
  - ウィンドウリサイズ時はサイズ不一致を検出してフレームバッファを作り直す。
  - 失敗時はセッション単位で自動無効化し理由を保持（`describe()` で表示）。例外でゲームを落とさない。
- プリセットは AMD 公表の FSR1 スケールそのまま: Ultra Quality 77% / Quality 67% / Balanced 59% / Performance 50% / OFF=ネイティブ。
- 操作系: **F9** キーでプリセット循環、`/utgfx fsr [off|ultra|quality|balanced|performance]`、`/utgfx` のステータス行にも FSR1 状態を表示。設定は既存 properties ファイルに `fsr.preset` として永続化。

### 1.2 UTフレーム生成（独自方式。FSR ではない）

ユーザー指示（steer）に基づき、本物の FSR フレーム生成が不可能な場合の代替として、**カメラ再投影（VR の timewarp / reprojection 系）による独自フレーム生成**を実装した。名称は一貫して「UTフレーム生成」とし、FSR とは呼ばない。

- 仕組み:
  - 実レンダリングしたフレームについて、ワールド描画直後の深度を履歴テクスチャへコピー（`ut_fg_depth_copy.frag`、gl_FragDepth 書き込みによるフォーマット非依存コピー）し、その時点の VP 逆行列・投影行列・カメラ位置/回転を保存する。カラーも renderWorld RETURN 時点（手・オーバーレイ込み、GUI なし）で履歴へ取り込む。
  - 次の描画フレームでは、実レンダリングの代わりに履歴フレームを**現在のカメラ**で再投影した画像を提示する（実レンダリングと生成フレームを交互に出すので、提示レートは実レンダリングレートの最大2倍）。
  - 再投影（`ut_fg_reproject.frag`）: 出力ピクセルごとに、履歴深度を非投影→現カメラで再投影する写像の固定点反復（高品質3回 / パフォーマンス1回）でサンプル元 UV を解く。カメラ後方・画面外・残差過大のピクセルは無補正の履歴画素にフォールバック。
  - **HUD/GUI はワープされない**: 生成フレームが差し替えるのは `GameRenderer.renderWorld` のみで、GUI はその後毎フレームネイティブ解像度・ネイティブレートで描かれる（要件どおり「ワープ後に合成」）。
  - 生成の発動条件（すべて満たす場合のみ）: 前フレームのキャプチャがちょうど1フレーム古い、同一ワールド、画面なし（インベントリ等を開いていない）、カメラ移動 ≤16ブロック かつ 回転 ≤45°、フレームバッファサイズ一致。不一致ならそのフレームは通常レンダリングする（フェイルセーフ）。
  - 深度キャプチャの差し込みは `WorldRenderer.render` の RETURN（引数5=ビュー回転行列、引数6=投影行列を実 jar のシグネチャで検証済み）。Sodium 等がこのシームを置換した環境ではキャプチャが来ず、生成は単に無力化される（壊れない）。
- 操作系: **F10** キーで OFF→高品質→パフォーマンス循環、`/utgfx fg [off|quality|performance]`、永続化キー `fg.mode`。FSR1 と併用可能（生成フレームは FSR 適用済み履歴をワープする）。
- **正直な限界（アーティファクトクラス）** — 仕様として明記する:
  - 動く物体（車両・プレイヤー・モブ・粒子・水面アニメ等）には物体ごとのモーションベクトルがないため、生成フレームでは**前フレームの位置のままカメラ分だけワープ**される。カメラ静止中は正しく見えるが、物体自体の動きは生成フレームに反映されず、実フレームとの間で「カクつき/ゴースト」として見える。FSR3 や DLSS FG のような物体追跡はしていない。
  - 遮蔽が解ける領域（カメラ移動で新たに見える部分）は履歴に情報がなく、端の引き伸ばし/フォールバック画素になる。
  - 提示フレームは最大で実フレーム1つ分古い情報を含む。入力遅延は実レンダリング間隔分増える。
  - FOV 変化（ダッシュ等）や画面シェイクのうち隣接フレーム間の差は、キャプチャ時の投影行列を再利用するため完全には再現されない。

### 1.3 変更・追加ファイル一覧

- 編集: `client/java/dev/ut/client/render/GfxSettings.java`（FSR/FG の状態・プリセット・F9/F10 キー・`/utgfx fsr|fg` サブコマンド・ステータス行・永続化）
- 新規: `client/java/dev/ut/client/render/fsr/GlSupport.java`（シェーダ読込/コンパイル、テクスチャ/FBO 生成、GL 状態の保存復帰 `GlState`、GpuTexture→GL ID 取得）
- 新規: `client/java/dev/ut/client/render/fsr/FsrRuntime.java`（FSR1 パス）
- 新規: `client/java/dev/ut/client/render/fsr/FgRuntime.java`（UTフレーム生成）
- 新規 mixin: `client/java/dev/ut/client/mixin/FsrFramebufferMixin.java` / `FsrGameRendererMixin.java` / `FsrWorldRendererMixin.java`（すべて `// session4-fsr` マーク付き）
- append-only: `ultimate_transportation.mixins.json` の client 配列末尾に上記3本を追加（JSON はコメント不可のためマークは付けられない）
- 新規シェーダ: `assets/ultimate_transportation/shaders/fsr_fullscreen.vert` / `fsr_easu.frag` / `fsr_rcas.frag` / `ut_fg_depth_copy.frag` / `ut_fg_reproject.frag`

---

## 2. フレーム生成の可否判定（本物の FSR 3 Frame Generation は mod 内実装不可能）

結論: **FSR 3 / FSR Frame Generation の本物は、この mod（Java + OpenGL の Fabric mod）内では実装できない。** 根拠は AMD 公式ドキュメントに基づく:

1. **プラットフォーム要件**: FSR 3 / FSR Frame Generation の対応 API は DirectX 12（CS 6.2/6.6）と Vulkan 1.x のみ。**OpenGL バックエンドは存在しない**。Minecraft Java は OpenGL/GLFW で動作する。
2. **スワップチェーンの所有権**: FSR FG は SDK が所有するプロキシ/ペーシング付きスワップチェーンを要求し、ゲーム側のスワップチェーンハンドルを `ffx::Configure` で SDK に渡す設計。Minecraft Java の提示は `MinecraftClient` 内部の `glfwSwapBuffers` であり、mod が差し替えたり SDK に渡したりできるスワップチェーンは存在しない。
3. **入力バッファ**: FG はレンダリング解像度の深度 + モーションベクトル、HUD なしカラー、reactive/transparency マスク、カメラベクトルを毎フレーム要求する。バニラレンダラはモーションベクトルバッファを生成せず、mod が全体分を後付けすることもできない。
4. **配布形態**: FG は AMD の署名済みプリビルド DLL（`amd_fidelityfx_loader_*.dll`）で配布される。Java mod の JAR に同梱して OpenGL プロセスから駆動する経路はない。
5. 参考: AMD 自身が FG の推奨条件を「平均 ~60fps 以上、120Hz 超ディスプレイ」としている。

ドライバーレベルの代替（mod 外、ユーザーの実機向け情報）:
- **AFMF 2**（AMD Software 24.9.1 リリースノートで OpenGL / Vulkan タイトル対応を明記、RX 6000/7000 系 + Ryzen 700M/800M）: Minecraft Java でもドライバ側で動作し得る。フルスクリーン/ボーダレス + VSync OFF が条件。
- Lossless Scaling（LSFG）: キャプチャベースのサードパーティ製フレーム生成。有料。こちらでは未検証。

この判定を受け、§1.2 の独自方式（カメラ再投影）を実装した。これは FSR でも FSR の模倣でもなく、VR 系 timewarp の応用であり、物体モーションベクトルを持たない点を含め限界を明示している。

---

## 3. ヘッドレス検証（実施済み）

実シェーダファイルそのものを、実 OpenGL 3.3 コアプロファイル文脈（Xvfb + llvmpipe、LWJGL 3.3.3）でコンパイル・実行して数値検証した。テストコードは `/tmp/fsr-test/`（リポジトリ外）。

- 全5シェーダ（頂点共有 + EASU / RCAS / ワープ / 深度コピー）: コンパイル・リンク成功。
- **EASU**: 合成パターン（斜めエッジ + チェッカー + ストライプ）を 67% から復元しネイティブ正解と比較。
  - 斜めエッジ帯: MAE 3.03（バイリニア 3.18）— EASU が優位。
  - 再現可能な解像度の内容（8px セル）: 全面 MAE 5.78（同 6.10）、チェッカー部 19.84（同 20.66）— EASU が優位。
  - 1px チェッカー（67% では Nyquist 超過）: MAE 118.67（同 100.49）— **EASU が劣る**。これは実装バグではなく、サンプリング限界を超えた内容はどのアップスケーラでも復元できず、エッジ強調型の EASU は MAE 基準ではブラー型より不利になる既知の性質。正直に記録する。
- **RCAS**: 勾配量が 39.07 → 61.54（+57%）と増え、EASU 出力との MAE は 4.42（暴走なし）。フラットな黒（0）と白（255）は EASU・RCAS 両方を通過しても完全なフラットを維持 — §1.1 の分母ガードが機能し NaN が出ないことを確認。
- **深度コピー**: サンプル4点すべてで元深度と完全一致。
- **ワープ（UTフレーム生成）**: 合成3Dシーン（壁 + 手前の箱）を既知 VP で描画し、履歴化してから検証。
  - 恒等ワープ（同一カメラ）: MAE 0.0（完全一致）。
  - Y 回転 +2°: チェッカーシーンで MAE 5.18（無補正の古いフレームは 44.77、約8.6倍改善）、滑らかなシーンで MAE 0.373（同 7.265、約19倍改善）。
  - フォールバック率 4.3%（遮蔽解除エッジ相当）、反復残差はほぼ 0 に収束。
  - 注記: この検証は「自前の行列規約の中でのシェーダ/反復/行列演算の正しさ」を示すもので、ゲーム内での深度規約との一致そのものは実機確認が必要（§5）。
- 検証中にテストハーネス側のバグ（深度コピー後に glDepthMask(false) が残り、正解画像の深度クリアが無効化されていた）を発見・修正した。出荷コード側は `GlState` が深度マスクを含む GL 状態を保存・復帰するため、この問題は起きない。
- **javac チェック**: GfxSettings + fsr パッケージ3本 + mixin 3本を、再構築したビルドクラスパス（mc-named.jar 等）に対してコンパイルし、**自ファイルのエラー 0** を確認済み。

---

## 4. インテグレータへの申し送り

1. **lang エントリ未追加**（lang ファイルは担当範囲外）: キーバインド名 `key.ultimate_transportation.fsr_cycle` / `key.ultimate_transportation.fg_cycle` の ja/en エントリ追加をお願いしたい。未追加でも動作はする（キー名がキー文字列のまま表示されるだけ）。
2. **THIRD-PARTY-NOTICES.txt への追記**: FSR1 シェーダは AMD MIT ライセンス。シェーダファイル内にはライセンス文を収録済みだが、mod 全体の `THIRD-PARTY-NOTICES.txt`（担当範囲外）にも AMD / FidelityFX FSR 1 の帰属を追記するのが望ましい。
3. **他チームのコンパイルエラー目撃情報**: 上記 javac チェックの際、Team C の `dev/ut/storage/VehicleChestStore.java` / `VehicleChestInventory.java` が、この MC バージョンの `net.minecraft.inventory.Inventories` API シグネチャ（`readNbt`/`writeNbt`/`split`/`remove`）と合わずエラーになることを確認した。自チームの範囲外なので未修正。統合時に要対応。
4. mixins.json への追加は済み。mixin のターゲットは実 jar のシグネチャで検証済み（mixin config は required のため、統合ビルド後のクライアント起動確認を推奨）。

## 5. 未検証事項（インテグレータ/ユーザーの実機確認が必要）

- ゲーム内での FSR1 の見た目・FPS 向上幅（ヘッドレスでは測れない）。
- ゲーム内での UTフレーム生成の挙動全般: 実際の深度バッファ規約との一致、提示タイミング、実レンダリングとの交互提示の滑らかさ。
- Sodium 併用時: FSR1 のフレームバッファ差し替えとの共存、FG の WorldRenderer シームが置換された場合の無力化が想定どおりか。
- セッション3の Vulkan RT サイドパスとの併用: FSR は OpenGL パス側の仕組みであり、RT パス描画時にどう振る舞うかは未検証（最悪でもセッション自動無効化で落ちない設計）。
- FSR1 + UTフレーム生成の同時 ON の見た目。
- 車両など動的対象に対する生成フレームのゴーストの実際の目立ち具合（§1.2 の限界がそのまま出るはず）。

## 6. エンティティ不使用について

本チームの実装はポストプロセスシェーダとフレームバッファ操作のみで、エンティティは一切使用していない（生成・参照ともにゼロ）。
