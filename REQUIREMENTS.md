# RL Clones 要求仕様・検証チェックリスト (REQUIREMENTS.md)

対象: Minecraft 1.20.1 / RLクローン
最終更新: 2026-10-05
現在のフェーズ: Round 10 実装済み・進行(ダイヤ装備への道)の改善中 / Round 11 設計済み(plan.md 25章)→ 実装待ち

## 運用ルール
1. 要求は本ファイルに追記する(ID・分類・受け入れ条件)
2. 1セッション = 1グループ(3〜4項目)。全部を1ターンに投げない
3. 設計=Opus / それ以外=Sonnet
4. 完了したらステータスを更新してコミット
5. 次セッションは 本ファイル + plan.md + 直近diff のみを読む(過去チャットを持ち込まない)
ステータス: 実装済 / 検証済 / 未実装 / 設計待ち

## ステータス一覧
| ID | 概要 | 分類 | 状態 | 次のアクション |
|---|---|---|---|---|
| R-01 | 採掘前のツール準備・作業台設置 | 実装 | 実装済 | 検証 |
| R-02 | かまどの作成・設置 | 実装 | 実装済 | 検証 |
| R-03 | 有害ブロック判定の訂正 | 修正 | 実装済 | 検証 |
| R-04 | 鉱石の採掘優先度を大幅に上げる | 調整 | 実装済 | 検証 |
| R-05 | 水辺の土確保→耕す→植える | 実装 | 実装済 | 検証 |
| R-06 | 水中の遊泳・魚狩り | 修正 | 実装済 | 検証 |
| R-07 | 不足アイテムをチャットで要求 | 実装 | 実装済 | 検証 |
| R-08 | 敵処理の多様化(武器攻撃) | 実装 | 実装済 | 検証 |
| R-09 | AI増加の最適化(思考力不変) | 設計 | 計測済み(前後比較のベースライン未整備) | Opusで設計(前後比較ハーネス)+検証 |
| R-10 | 無行動クローンの修正 | 修正 | 実装済 | 検証 |
| R-11 | 落下系ブロック埋没からの脱出 | 修正 | 実装済 | 検証 |
| R-12 | 遠距離攻撃時の遮蔽物対応 | 実装 | 実装済 | 検証 |
| R-13 | coward(退避)モードのコマンド | 実装 | 実装済 | 検証 |
| R-14 | バケツ作成と無限水源の構築 | 実装 | 実装済 | 検証 |
| R-15 | バフ/デバフの強化学習 | 設計 | 部分実装 | 観測空間への統合・報酬への寄与(Opusで設計) |
| R-16 | 地面に広がる効果残留の認知と学習 | 設計 | 部分実装 | 観測空間への統合・報酬への寄与(Opusで設計) |
| R-17 | 草(種)を歩きながら視線を振って壊す | 実装 | 設計済(plan.md 25章) | 実装済(S11-3。CI待ち) |
| R-18 | 木の伐採で一番上の原木まで取り切る | 修正 | 設計済(plan.md 25章) | 実装済(S11-2。CI待ち) |
| R-19 | 洞窟の深い穴: 降りる道を作る/危険な穴は塞ぐ | 実装 | 設計済(plan.md 25章) | 実装済(S11-4。CI待ち) |
| R-20 | 建造物(村・mod の建造物)を認識して探索 | 実装 | 設計済(plan.md 25章) | 実装済(S11-4。CI待ち) |
| R-21 | 余った原木を木炭にして燃料を確保 | 実装 | 設計済(plan.md 25章) | 実装済(S11-2。CI待ち) |
| R-22 | 水に浸からずに掘る(水中・浮上中の採掘をしない) | 修正 | 設計済(plan.md 25章) | 実装済(S11-1。CI待ち) |
| R-23 | 水中の息継ぎにドアの空気だまりを使う | 実装 | 設計済(plan.md 25章) | 実装済(S11-1。CI待ち) |
| R-24 | 洞窟の水中で角に張り付いて溺れない | 修正 | 設計済(plan.md 25章) | 実装済(S11-1。CI待ち) |
| R-25 | 耕すとき手持ちの種の数だけ一度に | 修正 | 設計済(plan.md 25章) | 実装済(S11-2。CI待ち) |
| R-26 | 余った松明を作物の近く→湧き潰しに使う | 実装 | 設計済(plan.md 25章) | 実装済(S11-2。CI待ち) |
| R-27 | 掘っているクローンと近くの別クローンでツールを交代 | 実装 | 設計済(plan.md 25章) | 実装済(S11-3。CI待ち) |

## 受け入れ条件

### 採取・整備
R-01 採掘前のツール準備: ツールなしで直下掘り・階段掘りを始める問題の修正。採掘前に(a)近くの作業台を使う(なければクラフト・設置) (b)ツールをクラフト (c)素材がなければ先に採取。受け入れ: ツールなしで掘削開始しない。素材なし→採取→クラフト→掘削の遷移がテストで確認できる

R-02 かまど作成: 丸石9個が入る状態、または生の肉/鉱石がある場合にかまどを作成・設置(近くに既にあれば利用)。受け入れ: 条件成立時に設置。既存かまどがあれば新規作成しない

R-04 鉱石優先度: 鉱石系の採掘優先度を圧倒的に上げる(丸石と同じ優先度になっている問題の修正)。受け入れ: 同距離で丸石と鉱石がある場合に鉱石を先に掘る(目安90%以上)。R-01の素材不足時の採取は壊れない

### 修正系
R-03 有害ブロック判定: 有害判定ブロックの上で乗り続けても実際には何も起きない場合、判定を訂正。受け入れ: 誤判定が解除される。真に有害な判定は維持(誤解除しない)

R-06 水中の遊泳: 上下するだけで泳がない問題の修正。進行方向へ水平移動し、魚などを見つけたら積極的に狩る。受け入れ: 水中で目標座標へ移動できる。魚発見→追跡→捕獲が成立

R-10 無行動クローン: 戦闘・逃走・作業のどれもしないクローンが発生する問題の修正。数が足りていても3行動のいずれかを必ず選択。受け入れ: 一定Tick連続で行動が空の状態を検知するテスト。協調戦闘シナリオで全クローンが行動を選択

R-11 埋没脱出: 砂利などに埋もれた際、掘る・ジャンプで上がるなどで脱出。受け入れ: 埋没テストで脱出成功率8割以上。窒息死しない

### 水・農業・連携
R-14 バケツと無限水源: バケツ未入手のクローンは積極的にクラフト(2個は不要)。入手後、最寄りの無限水源から水入りバケツを作り、拠点の近くに無限水源を構築。受け入れ: 水源3ブロックで無限水源成立。バケツを重複作成しない。拠点からの距離が閾値内

R-05 水辺の農業: 水辺に土がなく種を植えられない場合、水の下ブロックに隣接するブロックを破壊し土に変え、耕して植える。明るさ不足時は松明をクラフト・設置。受け入れ: 農地化→植え付けのE2Eテスト。暗所分岐(松明クラフト→設置)のテスト

R-07 アイテム要求: 行動に必要なアイテムがない場合、余っているクローンにチャットで譲るよう依頼。受け入れ: チャット送信(アイテム名・数量)→受領→タスク再開。連投しない

### 戦闘
R-08 敵処理の多様化: クリエイティブモードの敵処理が釣竿のみになっている問題。強い武器で攻撃するなど多様化。受け入れ: 所持武器・距離に応じて攻撃手段が切り替わる

R-12 遮蔽物対応: 敵が遮蔽物に隠れて撃てない場合、段差などを登って確認してから撃つ。受け入れ: 遮蔽物あり/なしで行動が分岐。「高所移動→視界確保→射撃」が観測される

R-13 cowardモード: コマンドでON/OFF。ON時は戦闘不可、逃走 or 隠れるのみ。受け入れ: コマンドで切替可能。ON時に攻撃行動ゼロ、OFFで通常復帰。競合: ONの間はR-08/R-12より優先

### 設計系(Opus)
R-09 AI数増加の最適化: クローン数を増やせるよう最適化。思考力を上下させる変更は禁止(観測削減・探索範囲縮小・判断頻度低下は不可 / 挙動に寄与しない処理の削除・バグ修正・計算効率化・キャッシュ・並列化は可)。受け入れ: 同一シードNエピソードで報酬分布・行動頻度・達成率が前後で統計的に同等。スループット改善が計測で示される。同時AI数上限が増える。実施順は最後

R-15 バフ/デバフ学習: 自分にかかるバフ・デバフを強化学習できるように。観測空間への追加(種別・残り時間・強度)、正規化、報酬への寄与。受け入れ: 観測に効果情報が含まれる。学習ログで効果と行動の相関が確認できる。既存性能を劣化させない

R-16 効果残留の認知: 地面に広がる効果付き残留を認知し、効果を強化学習。残留の位置・範囲・種別の観測、危険回避/利用の報酬設計。受け入れ: 残留範囲を観測できる。回避または利用行動が学習で発現

## 競合・依存
- 全項目が同じ意思決定コードに触るため 1グループ=1セッション を厳守
- 依存: R-14 → R-05(無限水源があると畑タスクが安定)
- 競合: R-13 ON は R-08/R-12 より優先 / R-04 と R-01(採掘優先度 vs 素材不足時の採取)
- R-09 は必ず最後(挙動不変の比較基準が必要)

## 既知のflakyテスト
- 対象: 溶岩の堀をエンダーパールで越えるテスト
- 対応: 診断を追加しない。@Tag("flaky") で分離してメインCIから除外。Issueに記録
- 恒久対策(別セッション可): 固定シード化 / sleepを状態待ちに置換 / tick依存の許容幅拡大

## コピペ用プロンプト
(1) 検証セッション(Sonnet・コード変更なし): 「REQUIREMENTS.md の各R項目について、リポジトリ内の実装とテストを照合して。(a) 各項目の実装ファイル/テスト名/状態(検証済・不足・要修正)を対応表として REQUIREMENTS.md 末尾に追記 (b) テストが無い項目は不足テスト一覧として報告 (c) コードは変更しない、テストも実行しない (d) コミット・pushし、run IDとURLだけ報告して終了(CIは待たない)」

(2) 実装セッション(Sonnet・グループ単位): 「REQUIREMENTS.md の R-xx, R-yy を実装して。(a) 変更方針を3行で報告 (b) 実装 (c) 受け入れ条件をテスト化 (d) ステータス更新してコミット・push、run IDとURLを報告して終了」

(3) 設計セッション(Opus・plan.mdを作る): 「R-09の設計をして。実装はしない。現状のボトルネックを計測・特定し、『挙動不変』の検証手順(同一シードNエピソードでの報酬分布・行動頻度・達成率の比較)を定義。削除/最適化候補と根拠をまとめ、plan.md に保存してコミット・push」

---

## 検証セッション結果 (実装・テスト対応表)

検証日: 2026-10-04 / コード変更なし・テスト実行なし(照合は静的に実施。CI結果は既存ランの記録のみ参照)
凡例: `ai/` = `src/main/java/com/rlclones/ai/` / テストはすべて `src/main/java/com/rlclones/gametest/CloneGameTests.java`
照合結果: 検証済 = テストがあり受け入れ条件を概ね満たす / 不足 = 受け入れ条件の一部にテストなし / 要確認 = 条件と実装に差あり
注: 上の「ステータス一覧」はR-09/R-15/R-16以外は未更新(更新は人間の確認後)。

### 対応表

| ID | 実装(ファイル: シンボル) | テスト | 照合結果 | 不足・注意 |
|---|---|---|---|---|
| R-01 | ai/CloneController: toolUp, hasPickFor, pickMakeableFor, runStrategy(STAIRS/SHAFT開始時の確認), runHarvest / ai/Crafting: makeable, plan(forcedTarget=ツルハシ) | makesAPickaxeBeforeMiningFetchingTheWoodFirst, usesTheCraftingTableNearbyForThePickaxe | 検証済(主経路)・不足あり | 直下掘り/階段掘りの開始経路のテストなし(元の不具合の経路。ただしStairMining/ShaftMiningの `wanted()` は元からツルハシ必須)。石のツルハシ(丸石を採取)分岐のテストなし |
| R-02 | ai/Crafting: furnaceWanted, plan, urgent, stationToPlace / ai/CloneController: drive(CRAFT pull) | makesAndPutsDownAFurnaceForRawFood | 不足あり | 鉱石(生鉄など)で作る分岐、近くに既存かまどがあれば作らない分岐のテストなし。実装の丸石条件は8個以上(かまどのレシピ数)で、要求の「9個」と1個差 |
| R-03 | ai/CloneController: judgeHarmfulContact, correctHarmful, onChat("SAFE") / ai/brain/Brain: unlearnHarmful, provenSafe | correctsABlockWronglyThoughtHarmful(学習側は既存の learnsMagmaRemovesItAndTellsOthers, learnsUnknownHarmfulBlock) | 不足あり | 「真に有害な判定は維持」を確かめるテストなし(実際にダメージを受け続ける場合は解除されないこと) |
| R-04 | ai/CloneController: oreReflex, runHarvest(石掘り中は鉱石を先に), drive(MINE pull) / ai/Senses: nearestBlock | quarryingTakesTheOresFirst, minesAnOreRightInFrontWhileExploring, anOreInSightIsTheFirstThingToDo | 検証済(決定論)・不足あり | 「同距離で鉱石を先に(目安90%以上)」の統計的な検証なし(単一ケースのみ)。R-01の素材不足時の採取との非干渉を直接見るテストなし |
| R-05 | ai/Farming: Job.SOIL/LIGHT, bank, soilish, needTorch, needDirt / ai/CloneController: runFarm | makesSoilBesideBareWaterAndLightsThePlot | 検証済(主経路)・不足あり | 暗所で石炭がなく仲間に松明を頼む分岐、土がなく仲間に頼む分岐のテストなし。R-14との連携(無限水源→畑)のE2Eなし |
| R-06 | ai/Motor: swimStroke, swimPitch / ai/CloneController: fishInSight, drive(HUNT 魚), runFight | swimsAcrossInsteadOfBobbing, huntsFishInTheWater(既存 divesDownInWater) | 検証済 | 息が切れそうなときの浮上、岸に上がる最終区間のテストなし |
| R-07 | ai/ItemAid: need, onChat, helpTick, spare / ai/CloneController: FEEDのマスク統合 / ai/Senses: nearestItem(贈り物の横取り防止) | asksForAPickaxeAndAFriendBringsOne | 検証済(主経路)・不足あり | 「連投しない」(同じ物は1分に1回: ItemAid.lastAsked)のテストなし。複数の頼みの競合、渡す側が足りない場合のテストなし |
| R-08 | ai/CreativePlay: DUELS, pickDuel, judgeDuel, strikeTick, snipeTick | creativeFightsInDifferentWays(既存 creativeHooksAMonsterFliesUpAndReelsItIn, creativeBreaksTheGroundFromUnderAMonster) | 要確認 | 受け入れ条件は「所持武器・距離に応じて切り替わる」だが、実装は試していない方法を先に・学習値・同じ方法を3回続けない、で選ぶ。距離は rod の可否と視認のみ、所持武器は参照しない(クリエイティブでは武器を生成する)。条件と実装に差あり |
| R-09 | ai/Prof(計測)。最適化: ai/Perception.update(視認距離で先に絞り込み・距離キー1回計算)、Perception.cachedThreats と Senses.threats(同一tick内キャッシュ)、CloneController.extraOptions と Crafting.hasWork(同一tick内キャッシュ)、ai/Motor(経路なしの再探索を最大4秒まで間引き) | manyClonesThinkWithinBudget(12体×300tick、1体あたり平均2ms未満であること) | 計測済み・比較基準なし | 80〜150µs/tick 程度(CI観測の最大176µs)。同一シードNエピソードの報酬分布・行動頻度・達成率の前後比較の基準(ハーネス)なし。要レビュー: Motorの再探索の間引きは「判断頻度の低下」に当たる恐れがあり、挙動不変の確認が必要 |
| R-10 | ai/Senses: strategyMask(敵がいる間は REST/FOLLOW を除外) / ai/CloneController: combatTick(HOLD連続の打ち切り) | neverStandsIdleWhileFriendsFight | 不足あり | 受け入れ条件の「一定tick連続で行動が空の状態を検知するテスト」(無行動の検知器)がない。無行動を防ぐ実装はあるが、検知する仕組み自体がない |
| R-11 | ai/CloneController: buriedReflex | digsItselfOutWhenBuriedByGravel | 検証済(単発)・不足あり | 「脱出成功率8割以上」は未計測(1回の試行のみ)。砂、横に空きのない場合、掘れない硬いブロックのケースのテストなし |
| R-12 | ai/CloneController: seekVantage, findVantage, clearShot | climbsUpToShootAnEnemyHiddenBehindAWall | 検証済(主経路)・不足あり | 遮蔽物がないときは登らない、という対照テストなし。足場がなくブロックを積んで登る分岐のテストなし |
| R-13 | clone/CloneManager: coward, setCoward / clone/CloneRoster: coward(保存) / command/CloneCommand: coward / ai/Senses: strategyMask | cowardModeOnlyRunsAndHides | 要確認 | 実際の攻撃回数がゼロであることは見ていない(選択肢にFIGHTが無いことだけ確認)。coward を見ているのは Senses.strategyMask のみで、CreativePlay(R-08の戦闘)、HUNT(動物狩り)、Explosives、Consumables(ポーション投擲)は対象外のまま。「ONの間はR-08/R-12より優先」を満たしていない可能性(R-12は戦闘行動の中なので結果的に無効) |
| R-14 | ai/WaterSource / ai/Crafting: firstBucketWanted, hasBucket / ai/brain/Brain: フラグ had_bucket | makesItsFirstBucketButOnlyOne, bringsWaterHomeAndMakesASpring | 検証済・不足あり | 受け入れは「水源3ブロック」だが実装は2×2の4ブロック(テストは4を確認)。基準の数値を揃える必要あり。拠点からの距離の閾値は明示的に検証していない |
| R-15 | ai/EffectSense: sample, bodyChange / ai/brain/Brain: learnEffect, effectValue, knowsEffect(保存・共有あり) / ai/Consumables(学習で悪いと分かった効果を牛乳で消す) | learnsWhatTheEffectsOnItDo | 部分実装 | 下記「R-15/R-16 の不足」を参照 |
| R-16 | ai/EffectSense: cloudHere, clouds, cloudKey / ai/Perception.update(AreaEffectCloudを知覚の候補に追加) | learnsALingeringCloudIsBadAndKeepsOut | 部分実装 | 下記「R-15/R-16 の不足」を参照。良い雲に入る行動のテストなし |

### R-15/R-16 の不足(部分実装)

実装済み: 効果ごとの価値を経験から学習(効果中の体力・満腹度の変化と、体の変化(速さ・攻撃力・防御・運など)から計算)、残留雲を色で認識して価値を学習、悪い雲から出て近寄らない、良い雲に弱ったときに入る、学習値の保存とクローン間のマージ、悪いと学習した効果を牛乳で消す。

足りないもの:
1. 観測空間への統合: StrategyState / CombatState に効果情報(種別・残り時間・強度)がない。残留雲の位置・範囲・種別も観測に入っていない(半径は雲のエンティティを直接参照)
2. 報酬への寄与: 効果の価値は強化学習の報酬(optionReward / stepReward)に入っていない。学習値は2か所の閾値判断(牛乳を飲む / 雲に近寄る・離れる)でだけ使われ、Qテーブルの学習には影響しない。回避・利用行動は学習で発現するのではなく手書きの方針
3. 正規化: 効果の強度・残り時間の正規化なし
4. 検証: 学習ログで効果と行動の相関を確認する出力がない
5. 設計上の注意(Opus): 状態に項目を足すと保存済みのQテーブルとリンク共有脳(clone brain)の互換、状態数の増加、既存性能の劣化(受け入れ条件)に影響する。設計を先に決めてから実装する

### R-09 の記録

計測済み(80〜150µs/tick 程度。CI観測の最大は176µs。内訳は strategy が全体の6〜7割で、経路探索はその内数で全体の約4割)。前後比較のベースラインは未整備。最適化の内容は上の対応表を参照。

### 不足テスト一覧

| ID | 不足しているテスト |
|---|---|
| R-01 | 直下掘り/階段掘りの開始経路でツールなしに掘り始めないこと / 石のツルハシ(丸石採取)の分岐 |
| R-02 | 鉱石でかまどを作る分岐 / 近くに既存かまどがあれば作らないこと |
| R-03 | 実際に有害なブロックの判定が解除されないこと |
| R-04 | 同距離で鉱石を先に掘る割合(90%以上)/ 素材不足時の採取との非干渉 |
| R-05 | 松明を仲間に頼む分岐 / 土を仲間に頼む分岐 / R-14との連携E2E |
| R-06 | 息継ぎの浮上 / 岸に上がる最終区間 |
| R-07 | 連投しないこと(1分に1回) / 複数の頼みが重なる場合 |
| R-08 | 所持武器・距離による切替(仕様の確認が先) |
| R-09 | 同一シードNエピソードの前後比較(基準の整備から) |
| R-10 | 一定tick連続で無行動の状態を検知するテスト |
| R-11 | 脱出成功率(複数試行)/ 砂 / 掘れない硬いブロック / 横に空きがない場合 |
| R-12 | 遮蔽物がない場合に登らないこと / ブロックを積んで登る分岐 |
| R-13 | ON中の実際の攻撃回数がゼロであること / クリエイティブ戦闘・狩り・TNT・ポーション投擲の扱い(仕様の確認が先) |
| R-14 | 拠点からの距離の閾値 / 水源の数の基準(3か4か)の統一 |
| R-15 | 観測空間・報酬への統合(実装後に追加) |
| R-16 | 良い雲に入る行動 / 雲の範囲の観測 |

### CI実績(照合時点)

- 全テスト通過: run 37221207689(a5eb9fa・1回目)、run 37222304270(1dfdb0a・1回目)。このとき Round 10 で追加した21件(batch r10*)も全件通過
- 同じコミットの再実行はどちらも失敗(a5eb9fa: ネザー往復・牛の囲い込み / 1dfdb0a: 溶岩の堀のパール)
- Round 10 追加テストは 87da8d6 以降の12ラン(再実行を含む。17ce6d0 と c2cbbf3 は失敗テスト名を未確認で除く)で失敗なし
- 2b9914f(失敗: 牛の囲い込み・板材を建物から取る)、49fbc8b(失敗: TNTを戦闘で使いボタンで起爆・食べ物を頼んで仲間が持ってくる)。いずれも Round 10 追加テスト以外

### 観測された不安定テスト(隔離は未実施・要判断)

「既知のflakyテスト」には溶岩の堀(パール)だけが書かれているが、CIでは他にも失敗が出ている(Round 10 追加テストではない既存テスト)。

- pensCowsWhenWheatPilesUp(最も多い) / visitsTheNetherAndComesBack / crossesWaterByBoat / fightsWhenCorneredInsteadOfHoppingAtWalls / goesForAnAdvancementWhenIdle / takesPlanksFromBuildingsButNotFromBases / usesTntInAFightAndPressesTheButton / asksForFoodAndAFriendBringsSome
- 上の3つ(takesPlanks…, usesTnt…, asksForFood…)は直近の2ランで初めて出た。Round 10 の変更(食べ物以外のアイテム要求のFEED統合、拾えるアイテムの絞り込み、採掘前のツール準備、再探索の間引き)との関連は未調査。別セッションで確認する
- Issue は未作成(今回は作成の指示なし)

### 長時間検証(ソーク): 自力でダイヤフル装備まで行けるか
- テスト: `soakHowFarCloneGetsOnItsOwn`(CloneGameTests、`required=false`なのでCIを落とさない)。リポジトリ直下の `soak.flag` があるときだけ動く(消せば無効)
- 内容: 木のある陸地(アリーナから3000ブロック以上離れた所)に6体を素手で出し、30分(36000tick)放置。各段階(木・作業台・木のツルハシ・石のツルハシ・かまど・石炭・鉄・鉄のツルハシ・鉄装備・ダイヤ・ダイヤのツルハシ・ダイヤ防具1〜4個)に初めて着いたtickをログ(`SOAK` で始まる行)に出す
- 制限: 敵モブの自然スポーンは切ってある(他のテストのアリーナを守るため)。ワールドはシード固定の1か所のみ

- 結果(run 37225966425, 36000tick, 6体, 地点 3152,67,40, 敵スポーン無し, 新規の脳):

| 段階 | 到達 | 最初のtick |
|---|---|---|
| 木・作業台・木のツルハシ | 6/6 | 〜1〜4分 |
| 石のツルハシ | 3/6 | 5000(他 13600, 16400) |
| かまど | 4/6 | 13600 |
| 石炭 | 3/6 | 14600 |
| 鉄インゴット以降(鉄ツルハシ・鉄装備・ダイヤ・ダイヤ防具) | 0/6 | - |

  - 死亡0、エラー0。終了時 Clone256 は満腹度0・HP10、Clone253 はHP5
  - Clone253(丸石33・板10・木のツルハシ)と Clone257(丸石53・板4・原木3)は最後まで石のツルハシを作らなかった(不具合の疑い)
  - オプションの割合(200tickごと、1080件): EXPEDITION 20.6% / none 21.2% / JOIN 13.9% / CRAFT 8.1% / GATHER_WOOD 7.7% / EXPLORE 6.6% / MINE 5.9% / FARM 5.6% / STAIRS 0.9% / SHAFT 0%
  - 結論: 鉄に届かない。下へ掘る行動がほぼ選ばれず(遊び扱いで外される)、遠征ばかり選ばれる。鉄装備がそろうと掘るのをやめる作りで、ダイヤを取りに行く段階が無い。原因と対策は `plan.md`(進行設計 P-01〜P-12)


## Round 11 要求(2026-10-05 登録。受け入れ条件は設計時に確定する)
- R-17: 種(草)の回収で、1つずつ止まって見て壊すのをやめる。移動中(走っている最中も)に視線の近くへ草があれば、視線を素早く回して前方の草を壊しながらそのまま進む。受け入れ: 草の上を一定速度で歩き抜けるあいだに、通り道の草(ツールなしで壊せる範囲)が壊れ、移動が止まらない(速度が落ちない)
- R-18: 木の伐採で、上のほうの原木を残したまま終わらない。受け入れ: 高い木(原木5個以上)を切ったあと、同じ木の原木が見える範囲に残っていない(高さの限界は足場を作る・登るなどで届く範囲で最後まで)
- R-19: 洞窟を探索していて、近くの穴が深い所へつながっているとき、降りられるようにブロックを置き、はしごで下までつなぐ。落ちると死ぬ穴で、階段もはしごも作らない場合は、落ちないように塞ぐ。受け入れ: (a)降りる穴: はしごが下まで付く(b)降りない穴: 落下で死ぬ深さの穴の縁がブロックで塞がれる
- R-20: 村や mod が追加した建造物を認識して探索対象にする。受け入れ: 建造物(例: 村の家・チェスト)が視界に入ったとき、それを建造物として覚え、近づいて中の探索(チェストの確認など)を行う。mod の建造物は、ブロックの集まり・チェスト・扉などから建造物として扱う
- R-21: 燃料不足でかまどが使われない問題。原木が余ったときは、かまどに入れて木炭を作る。受け入れ: 原木の余り(必要量を超える分)があり燃料が無いとき、かまどで木炭ができ、その木炭が燃料として使われる
- R-22: 水に浸かった状態(泳ぎ・浮かびながら)で採掘すると速度が落ちる。掘るときは水に浸からない状態で掘る。受け入れ: 採掘中に水中にいるとき、まず水から出る(足場を作る・岸に上がる)。水に浸からないで掘れる位置が無いときの扱いも決める
- R-23: ずっと水中で活動するとき、息継ぎのために水中にドアを置き、ドアが作る空気の中で息継ぎをして酸素を回復する。受け入れ: 水中に長くいて息が減ったとき、ドアを置き、その空気だまりで酸素が回復する
- R-24: 洞窟の水中で、角に引っかかって横へ動けば抜けられるのに張り付いて溺れる。受け入れ: 水中で位置が変わらない状態が続いたら、別の方向(横・上)へ動いて抜け出し、溺死を避ける
- R-25: 耕すとき、1ブロックだけ耕して終わらず、手持ちの種の数だけ一気に耕して植える。受け入れ: 種を N 個持っていれば、N マスを続けて耕して植える(耕せるマスがあれば)
- R-26: 松明が余ったら、植えた種(作物)の近くに置く(光で育つ)。さらに余ったら、湧き潰しに使う。受け入れ: 余った松明が作物の近くに置かれる。それでも余れば暗い所(敵が湧く所)に置かれる
- R-27: 階段掘りや直下掘りをしているクローンより、その近くで掘っていないクローンのほうが良い採掘ツールを持っているときは、交代する(ツールを渡す)。受け入れ: 近くの別クローンの採掘ツールが掘っているクローンより良いとき、渡して使わせる(渡す側は別の物を使う)
- 優先: 溺死対策に直結する R-24・R-22・R-23 を先に。小さいもの(R-18・R-21・R-25)は設計なしで実装できる

## Round 12(S11 の途中でユーザーから)
| ID | 内容 | 状態 |
|---|---|---|
| R-28 | 水源・畑を拠点(チェスト)から離す | 実装済(`WaterSource.SITE_GAP`=6。CI待ち) |
| R-29 | コマンドで指定したクローンのインベントリを見る | 実装済(`/rlclone inventory <name>`。チャット表示。CI待ち) |
| R-30 | ツルハシ無し・作れないとき、掘る系オプションを避け食料調達など別行動 | 実装済(`noPickUntil` 1200tick。CI待ち) |
| R-31 | 掘るとき適正ツール、無ければ素手/非ツールで(耐久を無駄にしない) | 実装済(`Equipment.bareSlot`。CI待ち) |
| R-32 | 未開拓の建造物を探して物色 | R-20 と同時に実装済(CI待ち) |

## Round 13(ユーザー: クローンをプレイヤーらしく)
| ID | 内容 | 状態 |
|---|---|---|
| R-33 | 共同プロジェクト(村づくり) | 実装済(`Persona` PROJECT。CI待ち) |
| R-34 | 個人の目標 | 実装済(`Persona.pull`) |
| R-35 | 好みの偏り | 実装済(`Persona.pull`) |
| R-36 | 実績収集 | 実装済(collector の ACHIEVE) |
| R-37 | 拠点の個性(花) | 実装済(`Persona.decorTick`) |
| R-38 | 動物との関わり | 実装済(名付け・様子見。餌やりは未実装) |
| R-39 | 持ち物の整理癖 | 実装済(拠点チェストを整頓。直接コンテナ操作) |
| R-40 | 学習による人間らしさ | 実装済(落下の危険地点を `DANGER` で共有・探索で避ける) |

## Round 14(ユーザー依頼「新しいアイディアを順番に全部」)
| ID | 内容 | 状態 |
|---|---|---|
| R-41 | 食料の貯蓄と配給 | 実装済(`Persona.pantryTick`・`wantPantry`。CI待ち) |
| R-42 | 道しるべ(松明) | 既存の `Lighting` が暗所に置く。追加なし |
| R-43 | 死亡地点の記憶 | 実装済(`Persona.noteDeath` 全員共有) |
| R-44 | 見て真似る(掘り場所の共有) | 実装済(`DIGSITE`。探索の行き先) |
| R-45 | 師弟(新生児は大人に付く) | 実装済(`Persona.pull` の young) |
| R-46 | 天候(雷雨で拠点へ) | 実装済(テストなし) |
| R-47 | 季節の行事(拠点に集まる) | 実装済(`FESTIVAL`) |
| R-48 | 装備の貸し借り・失敗ノート | 既存(R-27 と NEED の流れ・R-43)で代替。追加なし |
| R-49 | 日記 | 実装済(拠点チェストに本) |
| R-50 | 看板と地図・村人との交易・競争 | 未実装(交易は取引画面の操作が大きい。看板・地図・競争は後回し) |

## Round 15(戦闘:バニラに限らず mod のモブにも強化学習で)
| ID | 内容 | 状態 |
|---|---|---|
| R-51 | 見たことのない種類(mod のモブ)への対応 | 実装済(CI待ち): ①`Enemy` でなくても2回以上人を傷つけたと観察した種類は敵(`Senses.isHostileTo`) ②未知の種類は攻撃力・体力から危険度を見積もる(`priorDps`) ③初めて戦う種類のQ表を、同じ型(遠距離/爆発/近接×大小)の経験から軽く初期化(`Brain.combatTable` 転移) ④仲間を殺した種類は危険度を上げる |
| R-52 | 退路(傷ついたら拠点へ逃げる)| 実装済(CI待ち)。準備・地形・修繕・夜の防衛・集団戦術は未実装 |
| R-53 | 夜は武器が無い・傷ついたクローンは拠点へ帰る | 実装済(CI待ち) |

## Round 16(ユーザー採用 2026-10-09。設計は plan.md 45章)
| ID | 内容 | 状態 |
|---|---|---|
| R-54 | 建築: 増築・橋/階段/柵の補修・防衛設備(堀・落とし穴) | 一部実装: 壁の補修(`Persona.repairTick`)・壁と塔の協力建築(`proposeWall`/`proposeTower`、順番に積む `Plan.ordered`)。橋・堀は未実装 |
| R-55 | 村人との関係: 評判を上げる交易、ゾンビ村人の治療、村の防衛の手伝い | 一部: 交易は R-50 の `Trading`(評判はバニラの仕組みで自動)。治療・防衛は未実装 |
| R-56 | ネザー/エンド: ポータル後の要塞探索、ブレイズロッド収集、ドラゴン討伐 | 実装済(`ai/Endgame.java`、行動 `QUEST`)。ソークで確認: ネザーから目13〜14個を集めて帰るまで、自宅から目を持って出発し竜を倒して帰るまで(16体中9〜12体)、ネザーのポータルから竜の討伐・帰還までを1回の通しで(装備を持って開始、2本中2本、計11体)。何も持たない所からはダイヤのつるはしまで(16体中6体)、その先の通しは未達 |
| R-57 | レッドストーン: 自動ドア、感圧板の罠、ホッパー式の作物回収 | 一部実装・検証済: 自動ドア(小屋の入口にドア+感圧板。`Persona.proposeAutoDoor`、テスト `fitsAnAutomaticDoor` 通過)。罠・ホッパーは未実装 |
| R-58 | 鉱山運営: トロッコ線路・はしごつき縦坑・松明の間隔 | 既存で代替: はしご縦坑は `SHAFT`、松明は `Lighting`(暗所に置く)。線路は未実装 |
| R-59 | 大きな協力プロジェクトを複数のクローンで分担(橋・塔など。R-54〜58 の共通の土台) | 実装済(CI待ち): `Bases.Plan`・`PlanWork`・`Persona.proposeWall`(壁。橋・塔は未実装) |
| R-60 | 動物の繁殖管理(頭数の目標・間引き・餌の確保・柵の増設) | 実装済(CI待ち): 目標頭数・間引き。柵の増設は既存 `needsFences` |


## 品質改善 (2026-11-18)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| Q-01 | 学習表の保存・統合の堅牢化 | 最大カウント同士の統合でもQ値が正しい。不正寸法・切断データ・非有限値を安全に扱い、旧行動数からの復元を維持する | 実装済・JUnit検証済 |
| Q-02 | 経験バッファの時系列維持 | 周回後の保存・復元と小容量への統合で最新の経験を保持する | 実装済・JUnit検証済 |
| Q-03 | 安全知識の共有・学習入力の検証 | 訂正した安全知識をリンク・解除後も保持する。有害の直接観測を優先し、不正な学習入力を除外する | 実装済・JUnit検証済、GameTest検証待ち |


## 視認候補の最適化 (2026-11-18)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| O-01 | 視認する近傍64件の選別を最適化 | 同距離を含めて従来の全件安定ソートの先頭64件と一致する。遠距離記憶・観測頻度・視野・遮蔽判定を維持する。候補選別中の一時割り当てを削減し、比較ベンチマークを提供する | 実装済・JUnit検証済、比較ベンチマーク実施済 |


## 多数クローンのプロフィール問い合わせ対策 (2026-11-18)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| C-01 | 合成UUIDのMojangプロフィール補完を止める | 空/不正texturesは標準スキンにフォールバックし、クローンUUIDを認証サービスへ問い合わせない。通常プレイヤーの処理とAIの判断・学習頻度を維持する | 実装済・JUnit検証済、client-smoke確認待ち |

クラッシュの根本原因は未確定。HTTP 429単独をクラッシュの証拠とせず、元のlatest.log/crash reportを確認する。


## 鉱石採掘後の階段補修 (2026-11-18)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| S-REPAIR | 階段の足場の鉱石を掘ったら段を戻す | 完成前・深部・横通路の欠損を補修。補修材なしでは足場の鉱石を先に壊さない。補修時は自分を避け、段と頭上空間を保つ。壁の鉱石採掘は継続する | 実装済・専用GameTest 6件検証済 |


## 文明支援 第1弾 (2026-11-18)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| CIV-01 | 共同依頼掲示板 | 不足の自動登録とコマンドでの登録・閲覧・取消。重複更新、担当1体、予約期限・中断後の再割当、次元とチームの分離 | 実装済・単体テストと専用GameTest検証済 |
| CIV-02 | 共有倉庫からの配送 | 既知チェストへ移動・開封して必要分だけ取り出し、実物を運んで受け取りを確認。食料の備蓄、道具の耐久を維持 | 実装済・単体テストと専用GameTest検証済 |


## 大量クローンの重複計算削減 (2026-11-19)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| O-02 | 階段の保護範囲判定を直接計算 | 従来の全段走査と全方向・境界で一致し、掘り進み・完成・次元の変更に即応する | 実装済・単体/実サーバー検証済 |
| O-03 | 観察イベントの同じ範囲の取得を共有 | 同一tickの追加も反映し、イベントや学習回数を減らさない。保持する範囲数を制限し、prune/clearで解放する | 実装済・単体/実サーバー検証済 |

検証: 単体37件、実サーバー16件(観察学習等4件・階段補修6件・文明支援6件)成功。部品の比較計測はPERFORMANCE.mdに記録する。


## MOD防具・装備の活用 (2026-11-19)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| GEAR-01 | 名前空間に依存しない装備製作 | minecraft:名前空間のMOD装備も通常作業台レシピから認識し、改善する防具を製作・装備する | 実装済・専用GameTest検証済 |
| GEAR-02 | 素材の保持・倉庫取り出し | 装備を改善する素材を保護し、倉庫から調達する。完成品の防御/強靭さと所持済み装備も同じ基準で比較 | 実装済・専用GameTest検証済 |
| GEAR-03 | レシピ再読込 | 同じRecipeManagerへのデータ再読込後も素材判定を更新する | 実装済・専用GameTest検証済 |

Copper Age Backport Forge 1.20.1 / 0.1.5との実併用テストでも、倉庫の銅インゴット24個から銅防具一式を作成・装備することを確認。

今回の回帰検証: JUnit 37件、実サーバー22件（装備6件・観察等4件・階段補修6件・文明支援6件）成功。実MOD併用テスト1件も別実行で成功。

## 焚き火の調理継続と探索 (2026-11-19)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| FIRE-01 | 空き枠への補充と複数回の調理 | 実際の空き枠を基準に投入し、拒否を満杯と扱わない。完成後に残りの生食材を補充し、危険時・消火時は中断する | 実装済・単体/実サーバー検証済 |
| O-04 | 焚き火探索の不要な走査を削減 | 範囲・同距離順・最寄りの結果を維持し、点火済み焚き火の発見時に終了。同tickの変更を反映する | 実装済・単体/実サーバー検証済 |

今回の回帰検証: JUnit 40件、実サーバー29件（焚き火7件・装備6件・観察等4件・階段補修6件・文明支援6件）成功。

## 多人数向けの対象なし区画の除外 (2026-11-19)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| O-05 | 焚き火・近傍鉱石探索の区画フィルター | 対象を含まない区画だけを除外。負座標・チャンク/高さ境界・同tickの変更を含めて元の結果を維持。探索範囲・視認条件・学習頻度・人数上限は変更しない | 実装済・単体/実サーバー検証済 |

今回の回帰検証: JUnit 40件、専用GameTest 34件（区画探索5件、焚き火7件、装備6件、観察等4件、階段補修6件、文明支援6件）成功。探索処理の比較はPERFORMANCE.md参照。

## 経験による復旧と成果の表示 (2026-11-19)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| RL-RECOVERY | 状況別の水中スタック復旧学習 | 候補と試行回数を制約し、前進/離脱を成功として負傷・酸素消費を考慮。緊急操作・目標変更・脳切替を誤学習しない。旧データ互換、コピー/共有/保存を維持する | 実装済・単体/実サーバー検証済 |
| RL-EVIDENCE | 学習成果の実数表示 | brain/debugで実際の試行・成功・方向別評価が見える。保存される32セルの追加データに限定し、成長率の演出をしない | 実装済・単体/実サーバー検証済 |

今回の検証: JUnit46件、GameTest37件（復旧学習3件と既存回帰34件）成功。初版の対象は水中復旧。一般の作業手順の学習は別段階とする。

## 採掘対象の選び方の学習 (2026-11-19)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| RL-ORE | 既知鉱石の取りかかり方式を結果から選ぶ | 近い16件・同種・既知・安全・道具・予約を守り、方式ごとに異なる選択肢だけを試す。実破壊の確認後に時間/負傷/消耗を評価し、中断は成功にしない | 実装済・単体/実サーバー検証済 |
| RL-ORE-EVIDENCE | 保存と成果表示 | 水中復旧とは別の32セルで旧データ互換と共有/コピーを維持。brain/debugで方式別の実数を表示 | 実装済・単体/実サーバー検証済 |

今回の検証: JUnit49件、GameTest40件（採掘学習3件と既存回帰37件）成功。通常AIによる対象選択と実採掘、採掘保護の取消、未発見鉱石/道具不足での候補制約を確認。

## 残りの学習案の実装 (2026-11-19)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| RL-WORKFLOW | 採掘前の手順を実成果から比較 | 直接/照明/倉庫整理/道具準備を条件付きで選び、準備は80tickまで。実資源の採掘と時間・負傷・工具消耗で評価し、準備だけでは成功にしない | 実装済・単体/実サーバー検証済 |
| RL-ROLE | 不足と経験から役割を選ぶ | 食料/資源/製作/配送を実行可能な候補から選ぶ。危機・命令・既存driveを優先し、近くの同役割への集中を抑える。同チーム同次元の未充足依頼だけを参照する | 実装済・単体/実サーバー検証済 |
| RL-DEMO | 仲間の成功を自分で追試 | 視界内の同チームの成功だけを未試行方式のヒントにする。観察で自分の成功数・価値を増やさない | 実装済・単体/実サーバー検証済 |
| RL-ITEM-TRIAL | 品物を安全寄りに少量試用 | 健康・非戦闘・食料余裕があるとき新食材を1個試し、完食後100tick観測。標準装備は通常使用で観測し、未知の武器操作は危機中に試さない。記録128件まで | 実装済・単体/実サーバー検証済 |
| RL-PROGRESS | 成果の期間比較と保存・共有 | 各方式の直近16回とその前16回の実成功数を表示。保存・コピー・共有時にヒントと価値を保持し、別個体の履歴に架空の時系列をつけない | 実装済・単体/実サーバー検証済 |

今回の最終検証: JUnit62件、専用GameTest51件成功。新機能11件（準備・役割・配送・観察境界・食料/装備の試用と危機時の中断）と、既存回帰40件。独自加工機・装備スロット・非公開MOD動作の完全推定は対象外。

## 梯子付き縦坑の連続性 (2026-11-24)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| SHAFT-REPAIR | 欠損を残さず掘り下げ・昇降する | 2段落下の中間梯子、連続欠損、欠けた壁を実物で補修。材料不足・設置無効時は床を残す。深部再開は帰路を補修して続行し、既存梯子を床として壊さない | 実装済・専用GameTest検証済 |
| SHAFT-RESUME | 再開・既存経路・予約 | 中央へ移動して再下降でき、最後の梯子に降りてから帰還する。完成済み縦坑も通過時に補修。再開・帰還中も作業予約を保つ | 実装済・専用GameTest検証済 |

検証: JUnit62件、実サーバー63件成功（縦坑12件、既存回帰51件）。縦坑12件には従来の新規掘削・再開の2件も含む。

## 縦坑の鉱石と死亡集計の閲覧 (2026-11-24)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| SHAFT-ORE | 梯子上で露出/既知の届く鉱石を回収 | 梯子・帰路・道具・採掘権限・予約を維持。取り付け壁の鉱石は実建材と予備梯子で復元。中断時に欠損の補修を妨げず、列外へドロップを追わない。危険/道具不足は除外 | 実装済・単体/実サーバー検証済 |
| DEATHS-PAGES | 300件以上でも死因を追える | 死因/相手/行動/詳細を件数順、同数は安定順で8項目ずつ表示。総数・比率・クリック移動を用意。既存集計を消さない | 実装済・単体/実サーバー検証済 |

今回の検証: JUnit65件、実サーバー70件成功。露出鉱石の実回収、取り付け壁と梯子の復元、中断時の補修、材料/道具不足・溶岩の保留、300件の死亡集計と実コマンドのページ移動を確認。

## 生存改善 (2026-11-25)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| SURVIVAL-RETREAT | 負け戦の中断と再突撃抑制 | 実被害/与ダメージ・体力・敵数・装備・既存脅威で判定。回復または保留時間後に再判断し、勝てる戦闘や平常作業を維持 | 単体/専用・関連回帰検証済 |
| SURVIVAL-RETURN | 帰還の準備と経路優先 | 負傷・食料不足で帰還。深部は照明/建材/予備梯子を確認。階段の補修を先行し、変更された梯子経路を再確認。実資材を消費 | 単体/専用・関連回帰検証済 |
| SURVIVAL-THREAT | 経験に基づくMOD敵評価 | 実際の攻撃元の被害、発生元が明示された有害効果を反映。旧データ互換と保存/コピー/共有 | 単体/専用・関連回帰検証済 |
| SURVIVAL-LEARN | 撤退方式の生還学習 | 到達可能・安全な候補に限定し、低体力では探索しない。実移動＋危険消失40tick＋少ない負傷で成功。移動だけは不可、死亡は失敗、中断は取消 | 単体/専用・関連回帰検証済 |

検証: JUnit65件、専用・関連回帰GameTest82件成功（生存12件＋既存70件）。通常AIが実移動して撤退・安全確認を完了すること、実被害からの戦闘中断、毒の発生元学習、帰還物資と負傷時の階段/縦坑帰還、死亡時の最低評価、保存/コピー/共有・旧データ・中断を検証。ゲーム全体での生存率の改善幅は未計測。前回CIの広域テスト失敗は別途残っており、CI全体成功とは区別する。

## 遠距離の射線・曲射精度 (2026-11-25)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| BOW-PHYSICS | 実運動での照準 | 空気抵抗・重力・引き時間・射手の慣性と敵の移動を含む。到達不能なら撃たず、発射時の実角度で到達を確認 | 単体/専用・関連回帰検証済 |
| RANGED-POSITION | 味方を避ける立ち回り | 味方が射線を塞ぐとき、安全な側方位置と到達経路を探し、移動中は発射しない。弓・クロスボウ・投擲に接続 | 単体/専用・関連回帰検証済 |
| RANGED-FRIENDS | 発射直前の味方保護 | 視認記憶に限らない現在の味方、短期の移動、散布余裕、敵を外れて続く軌道、マルチショット左右も確認 | 単体/専用・関連回帰検証済 |
| BOW-LEARN | 実矢から偏差量を学習 | 4方式×8状態の固定表。実矢と標的を関連付け実ダメージだけ成功、外れ・期限は失敗、味方への着弾は-2。旧データ・保存/コピー/共有を維持 | 単体/専用・関連回帰検証済 |

検証: JUnit69件、専用・関連回帰GameTest90件成功（遠距離8件＋既存82件）。実際の直射3命中、曲射2命中、弓/クロスボウの側方移動後の実命中、動く味方/敵の背後/マルチショット側方の保留、充填済み投擲の中断、保存を確認。任意のMOD独自弾道や発射後の急な方向転換までの完全予測は対象外。CI全体の成功とは区別する。

## 地形戦闘の全8案 (2026-11-25)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| GROUND-COVER | 遮蔽射撃 | 隠れて溜め/装填し、射撃口へ出て実射し、戻る。発射位置に到着してから露出時間を数える | 単体/専用・関連回帰検証済 |
| GROUND-CHOKE | 狭所迎撃 | 複数の近接敵に対し対向壁のある狭所と退路を選ぶ。射撃/範囲攻撃には選ばない | 単体/専用・関連回帰検証済 |
| GROUND-HIGH | 高所の適用範囲 | 足場と上り経路・退路を検証。敵の射撃/登攀/飛行/転移/範囲攻撃を反映 | 単体/専用・関連回帰検証済 |
| GROUND-FORMATION | 前後衛の配置 | 射撃役は前衛を避けて側方へ、前衛は後衛の射線を塞がない位置へ。同じ場所への集中を避ける | 単体/専用・関連回帰検証済 |
| GROUND-FOOTING | 崖/溶岩回避 | 身体と周囲3×3の足場・危険ブロック・隣接退路を確認。変化した場所は捨てる | 単体/専用・関連回帰検証済 |
| GROUND-LURE | 開地へ誘導 | 狭く見通しの悪い場所から到達可能な開地へ移り、近接敵を引きつけて迎撃 | 単体/専用・関連回帰検証済 |
| GROUND-SPREAD | 範囲攻撃への散開 | 観測した爆発/有害効果のある敵には味方から離れた候補を使い、狭所を避ける | 単体/専用・関連回帰検証済 |
| GROUND-ADAPT | 優位喪失と学習 | 敵・射線・遮蔽・退路の変化を検証。実攻防で4方式×8状況を評価。移動のみは成功不可、死亡/誤射は-2、脳/次元の変更は取消、旧保存と共有を維持 | 単体/専用・関連回帰検証済 |

検証: JUnit69件、専用・関連回帰GameTest100件成功（地形戦闘10件＋既存90件）。遮蔽での溜め・実射・帰還と実ダメージ学習、上り経路、高所/狭所の敵能力による無効化、前後衛の射線分離、範囲攻撃への散開、実際の開地誘導、退路/遮蔽の破損、死亡/誤射の評価、旧保存/コピー/共有と脳・次元変更の取消を確認。ゲーム全体の勝率・生存率の改善幅とCI全体成功は別途評価する。

## 戦闘の停止条件・近隣防衛・共同製作・石材利用 (2026-11-26)
| ID | 内容 | 受け入れ条件 | 状態 |
|---|---|---|---|
| PILLAR-CEILING | 無駄な積み上げジャンプを止める | 身体の上昇空間、低い葉/横の張り出し、途中の天井、設置拒否、停滞を確認。同地点での反復を抑え、通常の2段積みと回収を維持 | 専用・関連回帰検証済 |
| DEFENSE-JOIN | 視認/近隣被害で参戦 | 作業より戦闘を優先し、実被害を同チームへ局所通知。危険な敵は集合し、安全な射撃支援は続ける。逃走/生存判断を維持 | 専用・関連回帰検証済 |
| ARMOR-POOL | 分散材料を共同製作 | 実レシピから必要数を算定し、認知する近隣の不足分だけ対面配送。二重予約・遠隔転送・複製なし、MOD防具対応、実消費と実製作 | 専用・関連回帰検証済 |
| CLASSIFY-REUSE | 同じ地形の再分類を省く | 最大512種類/スレッド。分類結果一致、ブロック変更・個体の危険知識は生評価、タグ更新で再計算。視認範囲は据え置き | 専用・関連回帰検証済 |
| MASONRY-USE | 石材を捨てず建築へ使う | 採掘石材を保持・収納し、家屋、通路、広場、屋根付き作業場で実使用。地盤・既存物・建築許可を守り、実際の在庫を消費 | 専用・関連回帰検証済 |

検証: JUnit69件、専用・関連回帰GameTest117件成功（戦闘安全/近隣防衛9件、共同資源/分類/建築8件、既存100件）。低天井・張り出し・途中の天井・保護イベント、通常の積み上げ/回収、可視敵への作業中断、実被害と近隣参戦、集合・射撃支援・チーム/通知間隔、鉄とMODレシピの銅による実防具、満杯/中断時の材料保存、分類同等性と更新、採掘石の保持、安山岩14個の実設置を確認。CI全体成功や実ワールド全体の性能/生存率の改善幅とは区別する。

## 8チャンク索敵
AC: 標準128ブロック、120ブロック先を認識、128超は除外、旋回時の遠距離再認識、近距離移動時の候補重複防止、遮蔽物/FOV/明るさと64件のLOS上限維持。範囲外の収集抑制と視野外の候補枠占有防止で最適化。既存設定は明示的に128へ変更。

検証済み: 単体69件、ゲーム内36件すべて成功（8チャンク境界、密集、旋回、近遠距離重複、壁、共同作業・戦闘回帰）。ビルド成功。実機でのFPS/TPS改善率は未測定。

## Population optimization 2/5/7/8
AC: known resource index invalidates on discovery/removal/eviction without leaking personal knowledge; remembered chest registry cache invalidates on record; exclusive chest reservations isolate worlds, release/reset/expire and do not duplicate items; direct learning stays immediate, replay debt is conserved and survives save/load/merge with bounded fair draining; optional remote calm vision defaults OFF, never skips physics/work/survival, wakes on damage/alerts and documents outcome differences. Unit/native regressions and build required before push.

ユーザー指定: 8は見送り。遠方クローンの索敵間隔・physics・作業更新には変更を入れない。2/5/7のみ実装。追加案は提示のみ。

## Distant render cosmetics (explicit user request)
AC: CLIENT-only configurable optimization defaults on beyond32 blocks; real player rendering, clone body/armor/held weapons, focused clone and near rendering preserved; only name/cape/armor glint/trim/shadows omitted at distance; no shared renderer mutation, no simulation/tick/range changes; policy boundary/disable/focus tests, dedicated server regressions, mixin transform client smoke and build before push.

検証完了: 探索/予約/学習の単体70件・関連ネイティブ78件成功（population-257-final.log）。描画追加後は単体72件・専用サーバー13件成功（render-population-server-final.log）。Xorg dummy/ソフトウェアGLによる実クライアント起動で全5描画フックの変換を検査し RLCLONES_RENDER_DETAIL_READY と CLIENT_READY を確認。配布JARのrefmapに全描画ターゲットのSRGマッピングを確認。距離外スキン重ね着の省略も追加。実ワールドでのFPS/TPS改善率や最大追加人数は未測定。

## Changed-terrain search reuse
AC: reuse exact section-local target positions across unchanged scans; point edits update only changed cell, including same-tick place/break/liquid/palette writes; bulk palette read/section replacement and tag reload invalidate safely; negative coords, world-height edges and original tie order preserved; no chunk loading or shared personal discoveries; live visibility/collision/hazard checks maintained; bounded weak cache, native reference-comparison/update tests, unit/build and client/server startup checks. Apply to near/peripheral ore, existing workstation and lit campfire searches.

検証完了: 単体72件・ネイティブ63件成功（terrain-cache-verified.log）。変更なし100回の索引再構築・区画内再走査が0、単一変更の差分更新、実際の爆発、液体置換、直接palette.set/getAndSet、一括read、タグ再読込、負座標・高さ端・最近傍同距離順、壁開放後の鉱石視認、未読込チャンク非生成を確認。空気区画の非空カウントを尊重する修正も検証済み。XorgソフトウェアGL実クライアントで TERRAIN_GUARD_READY / RENDER_DETAIL_READY / CLIENT_READY を確認、ビルド成功。FPS/TPS改善率は未測定。

## Consolidated hauling and terrain-aware unreachable memory
AC: civic resources top up an existing partial load before delivery when known stock is available, urgent food already carried is not delayed, supply retrieval can fill one request from multiple chests without stale-stock loops or overdraw; compatible already-carried requests for the same recipient share a delivery trip with leases/cancellation and actual pickup validation. Route/table/chest failure records are bounded and expire, invalidate after nearby block/palette changes, movement, world/chunk replacement, preserve partial paths/live safety and periodically retry dynamic obstacles. Audit busy-task evaluation; retain survival/reflex checks, do not disable unrelated behaviors without evidence. Native actual-transfer and failed-path reopening tests plus unit/build checks before push.

検証完了: 単体72件・ゲーム内83件成功、ビルド成功（haul-routes-final.log）。実配送で2倉庫から15個補充し手持ちの余剰1個と合わせ16個を一便で配送、同じ相手へ別資材2件の配送/予約解除、緊急食料即時配送、古い在庫の有限終了、満杯の持ち物へのスタック補充を確認。実A-starの失敗再利用と開口直後の再探索、近傍変更/液体/移動/世界/タグ更新/期限/記憶上限を検証。作業候補の全評価は開始と終了が中心で、安全・生活反射は維持。最初の古い倉庫テストは並行する別試験の在庫を参照していたためバッチ分離後に検証済み。実環境での追加人数/MSPT改善率は未測定。

## Exclusive active block mining
AC: all Motor.mine callers honor one active miner per block including logs/leaves/scaffolds/shafts; candidate reservations isolate level identity; real human digging takes precedence and abort/finish/disconnect/death releases or expires; target changes/interruption release actual claim/cracks, same-tick races cannot start duplicate breaking; other block stays available, no permanent reservation. Native actual mining and vanilla human start/abort lifecycle, dimension isolation and lease expiry; unit/build and mixin mapping checks before push.

検証完了: 単体72件・ゲーム内85件、ビルド成功（mining-claims-tests.log）。実Motorの重複抑止/別ブロック採掘/即時引継ぎ、実ServerPlayerGameModeの人間START/ABORT/死亡、予約期限・死亡・世界分離、階段/縦坑/鉱石学習/地形戦闘/設備の回帰を確認。人間の処理には介入せず受理済みの採掘状態だけ観測。新Mixinの配布JAR refmapも確認。

## Cornered counterattack
AC: repeated lack of reachable safe retreat directions or sustained inability to gain distance under close pressure switches FLEE to FIGHT; one blocked direction must try alternatives; portal/pearl/perch/corridor safety stays available; cornered commitment overrides repeated forced fleeing and regroup retreat, does not oscillate immediately, allows later retreat/newly opened routes; no enemy means no cornered combat. Bounded probes/cadence, unit and native real route/option/attack regressions before push.

検証完了: 単体75件・ゲーム内45件成功、ビルド成功（cornered-native.log）。実コントローラが閉室で強制FLEE/戦闘クールダウンからFIGHTへ移り、集団合流待ちをせずHP80の敵へ実ダメージを与えることを確認。横方向の逃走経路がある場合は反撃を強制せず、出口開放後は反撃保持時間内に退避へ戻れることを確認。純粋ロジックで距離改善/圧力消失/継続失敗も検証。臆病モードの戦闘禁止は維持。

## Broken stair ascent repair
AC: interrupted ascent checks known missing treads promptly, repairs from below with actual materials, preserves intact treads; self-occupied gap can safely vacate or make one bounded lift-and-place attempt, permitted known headroom clearance only; crowd/no materials/protected ceiling causes bounded waiting or abort without endless hopping, no placement in bodies/liquids or item duplication; normal stair jumps/swimming and existing ore repair/shaft/combat regression checks remain.

追加AC（ユーザー指定）: 回収/採掘の間の安全な障害物は有限範囲だけ除去し、既知階段や拠点の一時的損傷は作業後に実材料で補修。壁越しの音だけで到達不可な敵は無意味な警戒を繰り返さず、見える/被弾した際は再反応。自分を狙う認知済み敵を最短距離優先で切替（未被弾でも）。木/石のクワとシャベルはネザライト防具一式装備前には通常製作/更新/好奇心製作しない。

検証完了: 単体75件成功。階段/共同資源/生存/地形戦闘/弓/装備/文明/地形差分/縦坑/鉱石学習のゲーム内122件成功（practical-fixes-complete.log）。追加の壁掘削→戦闘継続修正後、関連71件成功、ビルド成功（combat-access-final.log）。実コントローラで頭上障害物の除去→欠けた段の実材料補修→上昇、低い通路の障害物採掘→アイテム回収、一時的な段の作業後補修、壁越し敵への開通→実攻撃、未被弾の近い追跡敵への切替、木/石クワ・シャベルの装備段階制約を確認。途中の実戦試験で見つかった地形戦術による掘削進捗リセットと上半分だけの開口を修正済み。
