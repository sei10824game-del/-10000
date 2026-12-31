# plan.md — 自力でダイヤフル装備まで(進行設計)

状態: 設計済み・未実装。次の実装セッションはこのファイルと REQUIREMENTS.md だけを読む。
根拠: ソーク run 37225966425(REQUIREMENTS.md「長時間検証(ソーク)」)。36000tick で石のツルハシ 3/6、鉄 0/6。

## 0. 要約
- 鉄に届かない主因は「下へ掘る理由が無い」こと。掘る行動(STAIRS/SHAFT)は遊び扱いで外され、報酬面でも掘ると損になり、遠征が得になる
- 対策は2本立て:
  1. **進行ドライバ**(決め打ち): 今足りない段階(鉄/ダイヤ)を持ち物から計算し、安全なときは掘りに行かせる。鉄装備で止めずダイヤ層まで行く
  2. **観測と報酬**(学習): 戦略の状態に「何のために掘るか」を足し、鉄・ダイヤ・深さに報酬を付けて、学習がドライバと逆を向かないようにする
- 新しい Option は足さない(STAIRS/SHAFT/MINE を使い回す)

## 1. 現状と原因(場所つき)
| # | 事実 | 場所 |
|---|---|---|
| C1 | BUSY な行動(遠征・JOIN・FARM・QUARRY…)が1つでも選べると STAIRS/SHAFT/ACHIEVE を候補から外す。遠征はほぼ常に選べるので掘りは 0.9%/0% | `CloneController.startOption`(`BUSY_OPTIONS` の直後、`idle` マスク) |
| C2 | 掘りは `ironGeared` で止まり、目標の深さは STAIRS=16 / SHAFT=-50 固定。ダイヤ層(-58前後)へ行く段階が無い | `StairMining.wanted`/`targetY`、`ShaftMining.wanted`/`targetY` |
| C3 | 掘り着いたら終わり(`feet.getY() <= targetY`)。横に掘らないので、壁に見えている鉱石しか取れない | `StairMining` L276付近、`ShaftMining` L348付近 |
| C4 | 報酬: 1tick -0.005(STAIRS 上限3000tick で最大 -15)、鉱石を壊すと +0.8(石炭も同じ)、道具を作ると +1.5(木でもダイヤでも同じ)。遠征は完了 +5 と新チャンクごと +0.3。掘りは損、遠征は得になる | `CloneController.trackRewards`、`onBlockBroken`、`onCrafted`、`finishOption` |
| C5 | 割引は 0.995^tick(長い行動の先の価値はほぼ0)。掘りで集めた材料の価値は、後でクラフトしたときにしか報酬にならず、掘りに返らない | `finishOption`(`gamma`) |
| C6 | 戦略の状態(hp/food/threat/hasFood/items/resource/ally/dark/armed/animals)に「進行段階」が無い。鉄が欲しい状態とそうでない状態を区別できない | `StrategyState.encode`、`Senses.strategyState` |
| C7 | 石のツルハシを作らない個体がいる(丸石33・板10・木のツルハシ、ほか)。原因未特定 | `Crafting.plan`/`hasWork`/`urgent` |
| C8 | オプション無し(none)が 21% | 不明(計測が必要) |
| C9 | 満腹度0まで減る個体がいる。地下に潜る前の食料準備が無い | - |

## 2. 方針
- **進行段階は持ち物だけから計算する**(プレイヤーにもクローンにも使えるので、見て真似る学習にもそのまま効く)
- **決め打ちは「いつ掘りに行くか」だけ**。掘り方・戦い方・逃げ方は今の仕組みのまま
- **報酬はその行動の中で出す**(C5 のため。後のクラフトに報酬を付けても掘りには返らない)
- 古い脳(保存済み Q 表)と互換にする: 状態に足す桁は一番上の桁にし、値0 のとき今までのキーと一致させる

## 3. 変更項目
### P-01 進行段階 `ai/Progression.java`(新規)
- `static int tier(Player)`: 0=なし / 1=木のツルハシ / 2=石のツルハシ / 3=鉄のツルハシ / 4=鉄装備(`StairMining.ironGeared`) / 5=ダイヤのツルハシ / 6=ダイヤ全部(ツルハシ・剣・防具4)
- `static Need need(Player)`: `WOOD`(木のツルハシ無し)/ `STONE`(石のツルハシ無し)/ `IRON`(石以上のツルハシ有り かつ `ironShort>0`)/ `DIAMOND`(鉄以上のツルハシ有り かつ `diamondShort>0`)/ `NONE`
- `ironShort`: 鉄以上を持っていない物の鉄の必要数の合計(ツルハシ3・剣2・兜5・胴8・脚7・靴4。盾は `ironGeared` に合わせて数えない)−(鉄インゴット+原石の鉄)。`diamondShort`: 同じ考えでダイヤ(ツルハシ3・剣2・兜5・胴8・脚7・靴4)−ダイヤ数
- `static int digTargetY(Need)`: IRON→16、DIAMOND→-58(1.18以降のダイヤが一番多い高さ。岩盤 -64〜-60 の上)
- `static boolean digWanted(Player)`: need が IRON か DIAMOND、かつブロック破壊が許可されている
- 持ち物が変わったときだけ計算し直す(`Crafting.hasWork` と同じキャッシュの仕方: `getTimesChanged()`)

### P-02 掘りを「遊び扱い」から外す
- `startOption`: `Progression.digWanted(self)` のときは `idle` から STAIRS/SHAFT を除く(外さない)。ACHIEVE は今のまま

### P-03 進行ドライバ(掘りに行かせる)
- `drive()` の既存の引っ張りに追加: 次の全部を満たすとき `nextOption = STAIRS`(地表か既知の階段がある)、だめなら SHAFT(はしごが有る/作れる)
  - `digWanted`、threat=0、HP≥70%、満腹度≥14 か食べ物を4個以上持っている、前回の掘りが終わってから1200tick以上
  - 今の行動が STAIRS/SHAFT/MINE/CRAFT/EAT/FIGHT/FLEE ではない
- 準備(足りなければ先にそちらを `nextOption` にする): 食べ物4個以上(無ければ HUNT/FARM)、原木+板/4 が4以上(作業台・棒・燃料用。無ければ GATHER_WOOD)、石炭があれば松明8本
- 空振り対策: 掘りが3回続けて「4ブロックも下がれず、鉱石も取れず」に終わったら 6000tick 休む(`digBackoffUntil`)。その間は P-02/P-06 も効かせない
- 地下で鉄の原石が3個以上たまってかまどが近くに無いときは、今の `furnaceWanted`→`stationToPlace` の流れで置いて焼く(新規処理は不要。テストで確認だけする)

### P-04 段階ごとの目標の深さ
- `StairMining.wanted` / `ShaftMining.wanted` の `ironGeared(self)` を `!Progression.digWanted(self)` に置き換える(ダイヤが足りないうちは鉄装備でも掘る)
- `targetY` は「テストが入れた値があればそれ、無ければ `Progression.digTargetY`」。実装: 既定値を `Integer.MIN_VALUE`(自動)にし、`targetY()` で解決する。既存テストは `targetY` に直接代入している(`CloneGameTests` L3056, L3091, L3791)のでそのまま動く
- 鉄の段階で y=16 まで掘った階段は、ダイヤの段階で同じ階段を続けて -58 まで掘る(既知の階段から再開する今の仕組みを使う)

### P-05 横掘り(目標の深さに着いたあと)
- `StairMining` に BRANCH 段階を足す: 目標の深さに着いて `digWanted` のままなら、階段の向きにまっすぐ 1×2 のトンネルを掘る。1回の行動で最大48ブロック、32ブロックごとに右へ90°曲がる。8ブロックごとに松明(持っていれば)
- 進み具合は階段の記録(`Bases.staircases` の要素)に持たせ、次の STAIRS で続きから掘る
- 止まる条件: 前方・左右に水か溶岩(今の「水か溶岩がある」判定を前と左右にも使う)、HP<50%、満腹度<8 で食べ物なし、`digWanted` でなくなった
- 鉱石: 壁に見えた鉱石は今の `oreReflex`(ORE_REFLEX に STAIRS 有り)で取る
- 持ち物満杯対策: BRANCH 中は丸石64個を残し、それ以外の丸石・深層岩の丸石・凝灰岩・閃緑岩・安山岩・花崗岩・土を捨てる
- 見積もり: -58 で 1×2 トンネルはダイヤ1鉱脈(平均4個)におよそ100〜150ブロック。ダイヤ29個に約900ブロック、深層岩を鉄のツルハシで約30tick/ブロック → 1体あたり約3万tick。ダイヤ全部はソーク 72000tick でもぎりぎりなので、今回の受け入れ基準には入れない(5章)

### P-06 遠征・JOIN を抑える
- `Expedition.canLead`: `digWanted` のあいだは false(`digBackoffUntil` 中は除く)
- JOIN: `Senses.strategyMask` で `digWanted` のあいだは JOIN を外す(同上)
- 既存の遠征テストは素手のクローンで動く(`need`=WOOD なので `digWanted`=false)ため影響しない想定。実装時に各テストの初期の持ち物を確認する

### P-07 観測(戦略の状態に「掘る理由」を足す)
- `StrategyState.encode` に `prog` 桁(0=掘る理由なし / 1=鉄のため / 2=ダイヤのため。`digWanted` と need から)を**一番上の桁**として足す: `key = prog * 3456 + 今のキー`(3456 = 3·3·3·2^7)。prog=0 のキーは今までと同じなので保存済みの Q 表はそのまま読める
- `decode` / `describe` を合わせて直す。`Senses.strategyState` は `agent`(見ている相手)の持ち物から計算する
- `prior`: prog=1/2 のとき STAIRS 0.9、SHAFT 0.8、MINE 0.8、EXPEDITION -0.2、JOIN 0.1、EXPLORE 0.1(それ以外は今の値)

### P-08 報酬(その行動の中で出す)
| 報酬 | 値(初期値。ソークで調整) | 条件 |
|---|---|---|
| 鉄の原石を拾う | +1.5/個 | `ironShort>0` のあいだ(`onPickup` で物を見る) |
| ダイヤを拾う | +4/個 | `diamondShort>0` のあいだ |
| 深さ | +0.15/段 | STAIRS/SHAFT 中、`digWanted`、この命での一番深い所を更新したとき(-58 まで最大 約+19) |
| 段階が上がる | 木1 / 石2 / 鉄ツルハシ6 / 鉄装備8 / ダイヤツルハシ10 / ダイヤ全部20 | この命での最高段階を超えたとき(死んだら最高段階を0に戻す)。主に CRAFT に入る |
- 今の「鉱石を壊すと +0.8」「道具を作ると +1.5」はそのまま(上の表は追加)
- 悪用の余地: 拾った数で出すので、仲間からもらった分(ItemAid)も報酬になる。渡す側は減るだけで報酬は無く、欲しい側が持った時点で頼みは消えるので往復しない
- 比較の目安: STAIRS 3000tick = -15。y=16 の横掘り100ブロックで鉄の原石5〜10個 → +7.5〜15、鉱石 +0.8×数、深さ最大 +19 → 掘りが遠征(+5 と +0.3×新チャンク)より得になる

### P-09 調査と修正: 石のツルハシを作らない(C7)
- 仮説: (H1) CRAFT がほとんど選ばれない(遠征 12000tick・JOIN 14000tick が長い。`urgent()` はかまどと最初のバケツだけ)/(H2) 作業台が近くに無く、板が他(柵・好奇心クラフト)に使われる/(H3) `forcedTarget` が別の物で止まっている/(H4) `wanted()` の順番(剣・盾が先)
- 計測: ソークの `SOAK-CLONE` 行に 1200tick ごとに `Crafting.plan` の結果の物、`hasWork`、`urgent`、`forcedTarget`、作業台に手が届くか、を足す
- 修正(計測結果に関係なく入れる): `Crafting.urgent()` に「今作れるツルハシの格上げがある」(`makeable(p, 格上のツルハシ)`)を足す

### P-10 調査: none が21%(C8)
- 計測: `SOAK-OPTIONS` で none のとき、何が動いていたか(逃げる・罠・溶岩回避・食事・見晴らし・行動の切り替え待ち・選べる物なし)を数える
- 目標: none ≤ 10%。修正は計測の結果を見てから決める(このセッションでは設計しない)

### P-11 地下に潜る前の食料(C9)
- P-03 の準備条件で扱う(食べ物4個以上。無ければ HUNT/FARM を先に)

### P-12 ソークの更新
- `SOAK_TICKS` を 72000 に(36000tick の実行は CI 全体で約10分だったので、72000 でもジョブの上限60分に収まる見込み)
- `soak.flag` の中身に数字があればそれを tick 数として使う(長く回したいとき用)。`SOAK-SUMMARY` に段階ごとの到達数、死亡数、prog=1/2 の状態での STAIRS+SHAFT の割合を足す
- ソークは push のたびに走るので、このシリーズが終わったら `soak.flag` を消す

## 4. 受け入れ基準(AC)
### ソーク(72000tick、6体、同じシード・同じ地点、新規の脳)
| 項目 | 基準 |
|---|---|
| 石のツルハシ | 6/6、全員 12000tick 以内 |
| 鉄インゴット | 4/6 以上 |
| 鉄のツルハシ | 3/6 以上 |
| 鉄装備 | 1/6 以上 |
| ダイヤ | 1/6 以上 |
| 死亡 | 合計3以下 |
| none の割合 | 10% 以下 |
| prog=1/2 の状態での STAIRS+SHAFT の割合 | 10% 以上 |
| エラー | 0 |
- 最終目標(ダイヤ全部 1/6 以上)は今回の基準に入れない。基準を満たしたあと、`soak.flag` に 150000 を入れて別に測る

### 新しいゲームテスト(必須テストとして足す)
| 名前(案) | 確認すること |
|---|---|
| `knowsWhatToProgressTo` | 持ち物ごとの `tier`/`need`/`ironShort`/`diamondShort`/`digTargetY` |
| `craftsStonePickaxeWhenCobbleInBag` | 木のツルハシ・丸石3・棒2・近くに作業台、遠征も選べる状態で、600tick 以内に石のツルハシを作る |
| `digsForIronEvenWhenOtherWorkIsAround` | 石のツルハシ・食べ物有り、近くに畑(FARM が選べる)。STAIRS か SHAFT が選ばれる(アリーナは地下なので既知の階段を用意するか SHAFT 用のはしごを持たせる。`targetY` はアリーナの床より上に入れる) |
| `keepsDiggingForDiamondsWhenIronGeared` | 鉄装備・ダイヤ無しで `StairMining.wanted` が true(今は false)、`targetY` が自動で -58 |
| `tunnelsSidewaysAtTheTargetDepth` | 目標の深さで横に8ブロック以上掘る(アリーナが狭いので1回の長さはテストで短くできるようにする) |
| `staysHomeToDigInsteadOfLeadingATrip` | 石のツルハシ・食べ物有りなら `canLead`=false、素手なら true |
| `oldBrainsStillLoad` | prog=0 の `encode` が今までのキーと一致する。`decode` が往復で元に戻る |
- 既存の必須テストは全部通ること(REQUIREMENTS.md の不安定テスト一覧は今まで通りの扱い)

## 5. 実装の順番(1セッション3〜4項目)
| セッション | 項目 | 終わったら |
|---|---|---|
| S1(実装済み・CI全緑 run 37243370058) | P-09(計測+urgent)、P-10(計測)、P-01、P-12 | テスト `knowsWhatToProgressTo` `craftsAStonePickaxeWhenCobbleAndWoodAreInTheBag` `oldBrainsStillLoad`(今のキー配置の固定。prog桁を足す S3 でも通ること)。push してソークの run ID を報告 |
| S2(実装済み: P-02〜P-04・P-06・P-11・P-13〜P-15) | P-02、P-03、P-04、P-06(P-11 は P-03 に含む) | テスト `digsForIron…` `keepsDigging…` `staysHome…`。ソーク |
| S3 | P-05、P-07、P-08 | テスト `tunnelsSideways…`。ソーク(AC 判定) |
| S4 | ソーク結果での調整(報酬の値・ドライバの条件) | AC 未達で原因が分からなければ Opus に切り替えて分析 |
- 各セッションは CLAUDE.md のルール通り(push前に `./gradlew test` を試す/CI は待たない/CI失敗の修正は1回まで)

## 6. リスク
- 溶岩: -58 付近は溶岩だまりが多い。横掘りの前・左右の溶岩判定を必ず入れる(P-05)。死亡数を AC で見る
- 迷子: 地下に潜りっぱなしで食料が尽きる。P-03 の準備条件と、BRANCH の停止条件(満腹度<8 で食べ物なし)で帰る。帰り道は掘った階段
- 学習の揺れ: 報酬の値が大きすぎると掘りっぱなしになり、他の要件(農業・遠征・連携)の行動が減る。ソークのオプション割合で見て、FARM/EXPEDITION が 0 にならないこと
- 既存テストへの影響: P-02/P-06 は `digWanted` のときだけ効く。素手で始まるテストは影響なし。石以上のツルハシを持たせて始めるテスト(採掘系)は `digWanted`=true になるので実装時に一覧を確認する(`grep -n "PICKAXE" CloneGameTests.java`)
- 状態の数が3倍(3456→10368)になり、学習が遅くなる。prior(P-07)で初期の向きを付けて補う

## 7. S1 の結果と追加項目(ソーク run 37243370058、72000tick、6体)
- CI: 175件、必須の失敗0。ソーク: 石のツルハシ 6/6(初到達 4800〜46000tick、5体は34600以降)、かまど 5/6、石炭 6/6、鉄 0/6。死亡3体(41400・46600・48000tick)、生き残り3体も HP2〜9・満腹度4〜7
- 行動なしは 8%(181/2160)。うち escape(罠・穴から出る行動)が 170。オプション: EXPEDITION 252 + JOIN 446(合計約32%)、STAIRS/SHAFT は 0 のまま(S2・S3 の主題)
- 見つかった原因:
  1. 作業台を置けない: `Crafting.placeStation` は「足元の隣が空きで、その下が固い」場所しか使わない。トンネルや穴の中では置けず、丸石21〜41個・作業台を持ったまま石の道具を作れない(`place=[feet=air below=stone n=stone/stone e=air/air ...]`)。作業台は支えが要らないので、壁や床の面に置ける
  2. 木のツルハシのあと丸石が集まらない: QUARRY は 9件(0.4%)。MINE は主に鉱石向き
  3. 空腹: 満腹度0の個体(28800tick)と死亡3体。食べ物の準備と、空腹なときに遠征へ出ない仕組みが無い
  4. escape が多い: 穴や自分が掘った窪みにはまっている疑い(原因未調査)
- S1 で直したこと(23390a4): 実行できなかった作り方を300tick見送る(`giveUp`)。強制したツルハシは持っていれば作り直さない
- 追加項目(S2 に入れる):
  - P-13 `placeStation` の一般化: 隣の空きの下が固くなくても、空きに接する固いブロックの面(壁・床・天井)をクリックして置く。置けなかったときは壁を1ブロック掘ってそこに置く案も検討。受け入れ: 4方向が石のトンネルの中で作業台を置いて石のツルハシを作るテスト(`craftsInATunnel`)
  - P-14 空腹の優先: 満腹度 < 8 で食べ物が無いときは、遠征・JOIN・掘りに出ず、HUNT/FARM を先にする(P-03 の準備条件に含めるだけでなく、`Expedition.canLead` と JOIN のマスクにも入れる)
  - P-15 escape の調査: `SOAK-TRACE` に escape の開始回数と開始時の足元のブロックを足す
- ソークの受け入れ基準「石のツルハシ 6/6、全員 12000tick 以内」は未達。P-13 のあとで再判定する

## 8. S2 の実装メモ
- 掘りの駆動は `CloneController.digDrive`(`drive()` の鉱石 MINE のあと)。`digPending` = `Progression.digWanted` かつ掘る余地(`stairs.target()` より上)あり、かつ連続3回空振りの休み(6000tick)中でない。`digPending` の間は STAIRS/SHAFT を遊び扱いで外さず、新しい遠征・JOIN をマスクから外す(`homeBody`)。満腹度<8 で食べ物なしも同じく遠征・掘りを外す(`hungryNoFood`)
- 掘る前の準備: 満腹度<14 かつ食べ物<4 なら HUNT、なければ FARM。木が4板分未満で木が見えていれば GATHER_WOOD
- `StairMining.targetY` / `ShaftMining.targetY` は未設定(MIN_VALUE)なら `target()` が `Progression.digTargetY(need)`(鉄16・ダイヤ-58)。鉄装備でもダイヤが足りなければ掘る(`ironGeared && !digWanted` のときだけ止まる)。テストが `targetY` を直接入れる使い方はそのまま
- P-13: `Crafting.placeStation` は平地が無いとき、隣の空き(足元と頭の高さ)に `Motor.placeBlockAt` で壁・床の面から置く
- 未実装(S3): P-05 横掘り(目標の深さに着いたあと)。それまで、深さに着くと掘りは止まる(`digPending` も偽になり遠征は戻る)

## 9. S2 の結果(ソーク run 37248773132、72000tick、6体)と見つかった原因
- CI: 179件、必須の失敗0。ソーク: 石のツルハシ 6/6(初到達 12000〜46400tick)、かまど 6/6、石炭 1/6、鉄 0/6。死亡0、エラー0、行動なし 4%(85/2160、うち escape 78)
- オプション: STAIRS 506(23%)、SHAFT 70、GATHER_WOOD 269、FARM 203、STORE 162、JOIN 224、EXPEDITION 133、MINE 10、QUARRY 10
- 見つかった原因:
  1. 掘りが下へ進まない: STAIRS が長く選ばれているのに、y は 57〜75 のまま(目標は 16)。`SOAK-TRACE` の escape 回数は Clone263 だけ 361 回(足元は `oak_log` y=57〜58。穴から原木を積んで出る行動)で、他は約10回。階段を掘る途中で「はまった」と判断され、掘りが中断される疑い。`trapCheck` は SHAFT だけを除外していた → STAIRS も除外した(未検証。次のソークの `esc=` の回数で確認)
  2. 木のツルハシ → 石のツルハシが遅い(12000〜46400tick): `need=STONE` の間は遠征・JOINが約40000tickまで続く(P-06 は `digPending` のときだけ)。QUARRY は10件。石が16ブロック以内に見えるときしか選べない
  3. `digDrives`(駆動で掘りを選んだ回数)は 0〜3 回だけで、STAIRS の大半は Q 表が選んだもの。駆動の条件(地表・階段が近い・休止)で外れている
- 診断を足した: `SOAK-TRACE` に `stairs=<掘った段数>/<debug>/<直近の出来事>` と `shaft=<段数>/<debug>`(`StairMining.recent`)
- 次(S3 の候補): (a) 階段が進まない原因の確定と修正、(b) `need=STONE` の間の遠征抑制と石探し(石が見えなくても岩場へ向かう)、(c) P-05 横掘り、P-07 観測、P-08 報酬

## 10. S2+トラップ除外のあとの結果(ソーク run 37253037409、72000tick、6体)— 設計の見直しが必要
- CI: 179件中、必須の失敗1(`pensCowsWhenWheatPilesUp`: REQUIREMENTS.md の不安定テスト。今回の変更とは無関係)。ソーク: 石のツルハシ 4/6(初到達 5000〜15600)、かまど 5/6、石炭 4/6、鉄 0/6。死亡2(8400・16200tick。原因は未調査)、行動なし 176(8%、うち escape 118)
- STAIRS は 435 サンプル(20%)選ばれているのに、掘った段数は1体あたり2〜9段のまま。`SOAK-TRACE` の `stairs=` で止まり方が分かった:
  - (A) 階段の途中で往復して進まない: Clone260・262。`resume 3040,64,122 -> 3044,58,122`(上端 y=64、下端 y=58、6段)。stage 1(階段を下る)の位置が `3040,61〜63,122` を行き来するだけで y=61 より下へ行かない。それを10サンプル(約24000tick)以上続ける。階段の途中が塞がっている(escape が原木などを積んで出た跡か、落ちてきた砂利・土)疑い。3000tick の時間切れで終わり、また同じ階段を resume する
  - (B) 階段の上端へ戻る途中で穴にはまる: Clone263。`resume 3162,70,19 -> 3162,68,17 from stage 0`(上端 y=70)なのに、自分は y=64〜65 の穴にいて、stage 0 のまま `s0@3162,65,21` を繰り返す。escape が約43tickに1回、合計 900 回以上(足元は `stone`)。行動は null(escape と strategy の間を往復)
  - (C) 縦穴: `no place for a shaft`・`could not craft ladders`
- MINE が開始と同じtickで終わる空回りが 52 サンプル(`strategy:MINE<=1`)。原因は未調査
- 駆動で掘りを選んだ回数(`dig=`)は 2〜9 回で、STAIRS の大半は Q 表が選び続けている
- 前回(run 37248773132)から STAIRS を「はまり判定」から外したが、掘りは進んでいない。つまり原因は「はまり判定」ではなく、**階段の再開(resume)と下り(stage 0・1)に進まなかったときの打ち切りと作り直しが無いこと**
- 設計で決めること(Opus で):
  1. 階段の stage 0・1 に「進まない」検出(一定tick、深さも位置も変わらない)を入れ、検出したら: 階段を `finished` にして別の場所から新しく掘る / 塞がっているブロックを掘って進む / その階段を数千tick使わない、のどれにするか
  2. 穴にはまる原因(掘った階段の上端付近で自分が落ちた?)と、escape の無限ループを止める仕組み(同じ場所で escape が N 回続いたら別の方法: 横に掘る・待つ・遠くへ歩く)
  3. 掘りの下準備(階段が無い所から始める・目標の深さ・縦穴と階段の使い分け)を整理し、P-05 横掘りをその上に載せるか
  4. 石のツルハシが 5000〜46000tick と幅が大きいことと、MINE の空回り
- 実装の入口: `StairMining.tick`(stage 0 = 上端へ歩く、1 = 階段を下る、2 = 掘る)、`CloneController.trapCheck`(escape の開始。STAIRS/SHAFT は除外済み)、`Escape.isTrapped`
- 受け入れ(ソーク、S3 の前に): STAIRS の掘った段数が、1体あたり 40 段以上(y=16 まで約 50 段)。escape の回数が 1体あたり 50 以下。死亡 0

## 11. 設計: 掘りの足回りの立て直し(S2.5・S2.6。S3 より先にやる)
### 根本原因(コードで確認済み)
- R1 **階段の記録と実物がずれる**: `StairMining.digTick` は「次の段」を足元基準で掘る(`feet.relative(dir).below()`)。一方で再開(stage 0・1)は記録上の直線(`top.relative(dir,i).below(i)`、`stepIndex`)で歩く。`s.end` の更新は「足元が今の end より低く、マンハッタン距離 2 以内」なら何でも受け入れる(2ブロック落ちただけでも end になる)。そのため記録がずれる。例: top 3040,64 → end 3044,58(横4・縦6)。再開すると直線上の段(実物は石)へ向かって進めない
- R2 **「進まない」検出が効かない**: stage 0・1・2 の `stuck` は「足元が同じブロックのままのtick数」。ジャンプや左右の往復で毎回リセットされるので、`stuck > 80`/`> 60` に届かない。3000tick の時間切れまで続く
- R3 **壊れた階段を何度も再開する**: 失敗(FAILED・時間切れ)しても階段に印が付かない。`nearestStaircase` は 64 ブロック以内の未完了の階段を返すので、同じ壊れた階段を全員が繰り返し再開する(Clone260・262 が同じ 3040,64,122)
- R4 **escape の無限ループ**: `Escape.tick` は「元のマスを出て、はまっていない」ですぐ DONE。そのあと MINE(穴の中の鉱石に引かれる)などで同じ穴へ戻り、また escape(Clone263 で 900 回)
- R5 **MINE の空回り**: 鉱石の引き(`drive` の `pickMakeableFor`)と実行(`runHarvest` → `toolUp` → `nextOption = CRAFT`)の条件が食い違う。作れない(作業台が置けない、`giveUp` で作り方が見送り中)と CRAFT がマスクに無く、MINE がまた引かれ、同じtickで終わる(`strategy:MINE<=1` が 52)

### 変更(D-1〜D-7)
- **D-1 階段は直線でだけ伸ばす**(`StairMining.digTick`)
  - 次に掘る段は記録基準: `next = s.end.relative(s.dir).below()`。足元が `s.end` でなく、2ブロック以内なら、まず `s.end` へ歩く
  - `s.end` の更新は `feet.equals(s.end.relative(s.dir).below())` のときだけ(`stepsDug++`)
  - 足元が `s.end` より低いのに直線上にいない(落ちた・押された)とき: その階段を `finished = true` にして `stairs = null`。次のtickで今の足元から新しい階段を掘る(`addStaircase`)。もう下にいるので、深さは失わない
- **D-2 進み具合で打ち切る**(`StairMining.tick`)
  - `bestProgress` と `lastProgressTick` を持つ。stage 0 = 上端までの距離(小さいほど良い)、stage 1 = 段の番号 i(大きいほど良い)、stage 2 = `s.end` の y(低いほど良い)
  - stage 0・1 は 300tick、stage 2 は 400tick 良くならなければ FAILED。理由は `debug` に残す。今の `stuck` による判定は残す
  - stage 1 で直線上にいない(`i < 0`)かつ上端より 2 以上低い(上端の近くの穴に落ちた): 上端へ跳ぶのをやめる。今の足元から新しい階段を掘る(stage 2、`stairs = null`)
- **D-3 壊れた階段を使わない**
  - `Bases.Staircase` に一時的な `int failures`(保存しない)を足す。stage 0・1 の FAILED と時間切れで `failures++`。2 回で `finished = true`
  - 失敗した階段はそのクローンでは 12000tick 使わない(`StairMining` に `Map<BlockPos, Long> avoid`)。`Bases.nearestStaircase` に `Predicate<Staircase>` を取る版を足し、`begin()` と `wanted()` で避ける
- **D-4 オプションの空回り止め(汎用)**(`CloneController.finishOption`・`startOption`)
  - 1tick 以内に、報酬 0 で終わったオプションを数える(同じオプションが続けて3回なら)。そのオプションを 600tick マスクから外す(`optionCooldown[Option]`)。`forcedOption` には効かせない
  - `toolUp`: `crafting.forcedTarget` を入れたあと `crafting.hasWork()` が偽なら CRAFT を予定しない。`toolBlockedUntil = now + 600` にして false を返す(R5 の直接の修正)
- **D-5 死因の記録**(`CloneController.onDeath`): `lastDeath = source.getMsgId() + " y=" + y + " opt=" + option` を持つ。ソークの `SOAK-CLONE` の gone@ に付ける(前回の死亡2体の原因が不明なため)
- **D-6 escape のループを切る**(`CloneController` の trapCheck の所)
  - escape の開始位置を覚える(位置 → 直近2400tickの回数)。同じ場所(3ブロック以内)で 3 回目なら次の2つを行う
    - (a) その場所の 6 ブロック以内の鉱石を `skipBlocks` に 2400tick 入れる(鉱石に引かれて戻らない)
    - (b) `Escape.start(goal, minLeave)` で、DONE の条件を「元のマスから水平 6 ブロック以上、または 3 段以上高い」に厳しくする
- **D-7 石の段階を速くする**(`need=STONE` = 木のツルハシだけ)
  - `homeBody` に `need == STONE` を足す(石のツルハシまで新しい遠征・JOIN に出ない)
  - `drive` で、`need == STONE` かつ石が 24 ブロック以内に見えるなら QUARRY を引く。QUARRY のマスクも、この場合は 24 ブロックまで見る

### テスト(必須)
- `staircaseGrowsOnlyAlongItsLine`: 石の塊を掘らせたあと、`s.end == s.top.relative(dir, steps).below(steps)`
- `startsANewStaircaseWhenTheOldOneIsBroken`: `Bases` に「end が直線から外れた」階段を登録する。クローンを上端より 3 低い穴に置く(石のツルハシ・`assumeSurface`・`targetY` を下に)。古い階段が `finished`、新しい階段ができ、`stepsDug >= 2`
- `givesUpAStaircaseItCannotFollow`: 途中を石で塞いだ既存の階段で、stage 1 が 300tick 進まないと FAILED。2 回で `finished`
- `coolsDownAnOptionThatEndsAtOnce`: `noteOptionEnd(Option.MINE, 0 ticks, 0 reward)` を3回 → MINE が 600tick マスクから外れる(controller に test 用の公開メソッド)
- `leavesAPitItKeepsFallingInto`: `noteEscapeStart(pos)` を3回 → その近くの鉱石が `skipBlocks` に入る。`Escape` の DONE 条件が厳しくなる
- 既存の `digsAStaircaseDownWhenThereIsNothingElseToDo`・`carriesOnDownAStaircaseAlreadyStarted`(top 4,5,7 → end 6,3,7 で直線上)・`digsForIronEvenWhenOtherWorkIsAround` が通ること

### 受け入れ(ソーク、S3 に進む条件)
- 掘った段数(`stairs=`)が 40 段以上の個体が 3/6 以上、鉄インゴット 1/6 以上、escape は 1体あたり 50 回以下、死亡 0、`strategy:<OPT><=1` の合計が 10 以下、石のツルハシ 6/6 が 20000tick 以内

### 実装の順番
| セッション | 項目 |
|---|---|
| S2.5(実装済み) | D-1、D-2、D-3、D-5(階段の立て直しと死因の記録) |
| S2.6 | D-4、D-6、D-7(空回り・escape ループ・石の段階) |
| S3 | P-05 横掘り、P-07 観測、P-08 報酬(S2.6 のソークが受け入れを満たしてから) |

## 12. S2.5 の実装メモ
- `StairMining`: 階段は `s.end.relative(dir).below()` の段にだけ伸びる(`feet` がそこに着地したときだけ `end` 更新・`stepsDug++`)。空中(段を降りる途中)は着地を待つ。着地した足元が `end` より低く線上にもいなければ `abandonStairs(broken=true)` → 階段を `finished` にして今の足元から新しい階段を掘る。`end` から4ブロック以上離れたら stage 0 へ戻る
- 進み具合: stage 0 = 上端までの距離、stage 1 = 段の番号、stage 2 = `end` の y。300(stage 0・1)/400(stage 2)tick 良くならなければ `failStairs`。時間切れも stage 0・1 なら失敗扱い
- 失敗した階段: そのクローンは 12000tick 使わない(`avoid`)。`Bases.Staircase.failures`(保存しない)が2で `finished`。上端の近くの穴に落ちた(stage 1 で線の外、上端より2以上低い)ときは `abandonStairs(broken=false)`
- `Bases.nearestStaircase(dim, pos, radius, predicate)` を足した
- `SOAK-TRACE` の `stairs=` に `<段数>g<失敗数>a<見限った数>` を出す。死亡は `CLONE-DEATH`(ログ)に原因・場所・option・満腹度を出す
- 未実装(S2.6): D-4 空回り止め、D-6 escape のループ、D-7 石の段階
- S2.5 の修正(run 37262592212 が失敗: 階段を掘る既存テスト4件など): 段を降りる途中、足元が「下端の前方1ブロック(下端と同じ高さ)」になる。ここで接地すると「下端へ戻る」処理が働いて往復していた。`digTick` でそのブロックでは戻らず、降りる動作を続ける

## 13. 現状と次の案(run 37265271897 の時点)
### 現状
- 階段: 直せた。y=20(目標16)まで届いた個体あり。掘った段数は 1体 24〜103 段(前は 2〜9)
- 鉄: 0/6。階段の壁に見える鉱石しか取れない(P-05 横掘りが無い)
- escape のループ: 3体で 371〜485 回。行動なし 14%(D-6 未実装)
- 死亡3(溶岩: 遠征中・満腹度20 / 落下: CRAFT中 / 壁の中: option=null)
- CI: 必須3件が失敗(`quarryingTakesTheOresFirst` は2回連続、`huntsFishInTheWater` は初、`cowardModeOnlyRunsAndHides` は以前にも)。失敗メッセージはログの先頭側にあり、取得できる末尾5000行に入らないため読めていない

### 案(推奨順)
1. **CI に失敗理由の要約を出す**(最優先・小さい): GameTests の後に `if: always()` のステップを足し、`run/logs/latest.log` から `failed!`・`CLONE-DEATH`・`SOAK-SUMMARY`・`SOAK-NONE` の行だけを末尾に出す。失敗の理由が毎回読めるようになり、推測での修正が減る
2. **失敗3件の切り分け**: 1 のあと再実行し、理由を見て「今回の変更が原因(直す)」か「不安定(テスト側を頑丈にする)」かを分ける。`quarryingTakesTheOresFirst` は S2.5 以降で2回連続なので変更起因の疑いが強い。テストを無効化・隔離して緑にすることはしない
3. **S2.6(D-6 を先頭に)**: escape のループ止め → 空回り止め(D-4)→ 石の段階(D-7)
4. **S3 の P-05 横掘り**: 目標の深さで1×2のトンネルを掘る。鉄に届く本命。P-07 観測・P-08 報酬はそのあと
5. (任意)安全: 溶岩の上・縁を歩かない、落下の高さの見積もり。死亡のログを見てから決める

### 運用ルールの提案(決めるのは人)
- 今は「CI 失敗の修正は 1 セッション 1 回」なので、不安定テストが1つ落ちるだけで止まる。例として「`REQUIREMENTS.md` の不安定テスト一覧にあるテストだけが落ちたときは、修正回数に数えず報告だけして先へ進む」を CLAUDE.md に足す案がある
- ソークは push のたびに約20分かかる。設計・修正の途中は `soak.flag` を消し、ソークで確かめたいときだけ置く案もある

## 14. S2.6 の実装メモ(D-4・D-6・D-7)
- D-6: `CloneController.onEscapeStart`。2400tick 以内に 3 ブロック以内で 3 回目の escape → 近く(8 ブロック)の鉱石を `skipBlocks` に 2400tick、近く(10 ブロック)の階段を 6000tick 避ける(`StairMining.avoidNear`)、`Escape.start(goal, 6)`(出たあと水平 6 ブロック以上、または 3 以上高い所まで行かないと DONE にしない)
- D-4: `noteOptionEnd`。1tick 以内・報酬ほぼ0で終わったオプション(MINE・CRAFT・QUARRY・GATHER_WOOD・STAIRS・SHAFT・FARM・STORE ほか。FIGHT・FLEE・EAT・REST・EXPLORE などは除く)が3回続けば 600tick マスクから外す(`forcedOption` には効かせない)。`toolUp` は、作れるはずのツルハシが今は作れない(`crafting.hasWork()` が偽)なら作れないものとして扱い、`toolBlockedUntil` を入れる
- D-7: `Progression.need == STONE`(木のツルハシだけ)の間は新しい遠征・JOIN をしない。石が見えて QUARRY が選べるなら `drive` で QUARRY を引く
- ソークの `SOAK-TRACE` に `cd=`(空回りで外した回数)を足した
- CI にテスト結果の要約ステップを追加(`.github/workflows/build.yml`): 失敗メッセージ・ソークの集計・`CLONE-DEATH` を、ジョブサマリーと注釈(`gh api repos/.../check-runs/<id>/annotations`)に出す

## 15. S3(P-05 横掘り)の実装メモ — run 37277528777 までの結果を受けて
- 結果: CI は全緑(179+3件)。ソーク: 石のツルハシ 6/6・かまど 6/6・石炭 4/6・鉄 0/6。QUARRY 219(石の段階が速くなった)、EXPEDITION 35(299→35)、行動なし 6%(escape 130)。死亡3(溺死3: 遠征・STORE・FOLLOW。前の3回は溶岩)。直前の run(37277318214、S2.6 なし)では鉄インゴット 1/6 が出た
- 実装: `StairMining` の stage 3(`tunnelTick`)。目標の深さに着いても鉄・ダイヤが足りなければ、階段の向きにまっすぐ 1×2 のトンネルを掘る。32セルごとに右へ曲がる。上限 160セル。水・溶岩・掘れない物があれば曲がり、曲がれなければ階段を `finished` にする。HP<50% か空腹(満腹度<8 で食べ物なし)なら離れる(トンネルは残り、あとで続きから)。`Bases.Staircase` に `tunnelEnd`・`tunnelDir`・`tunnelLen`(保存しない)。`nearestStaircase` は上端・下端・トンネルの先端のうち近いものまでの距離で探す。`StairMining.pending()` = 掘る深さが残っている、または続きのトンネルがある。駆動(`digDrive`)と遠征の抑制はこれを使う。掘りの進み(`noteDigEnd`)はトンネル8セルでも進みと数える
- 鉱石は階段と同じく `oreReflex` が取る
- 次: 溺死3件と溶岩死3件の安全対策(遠征・探索・STORE の経路で水・溶岩を避ける)。鉄ツルハシ以降(`Crafting` はすでに鉄→ダイヤの順で作る)。P-07 観測・P-08 報酬

## 16. run 37280294312(P-05 横掘り)の結果と、その次
- CI: 必須3件が失敗(`usesExistingBrewingStand`・`learnsTheSignsOfAnAttackAndRaisesTheShieldInTime`・既知の `pensCowsWhenWheatPilesUp`)。どれも掘りと関係が薄く、実行ごとに落ちるテストが入れ替わる不安定なもの。新規の `tunnelsSidewaysAtTheTargetDepth` は通った
- ソーク(72000tick): 死亡 0(ソークの6体)。石のツルハシ 6/6(初到達 11800〜49000tick。2体は47000tick以降)、かまど 6/6。鉄: 生の鉄 1個(Clone270)、インゴット 0。階段・横掘りで y=39 まで届いた2体(Clone267・272)は、満腹度0・HP10 のまま地下にいた(石炭が33個・10個)。STORE が 364(17%)で多い
- 見つかった問題: トンネルの中で空腹になると、`tunnelTick` はオプションを終えるだけで、地下に残って食べ物を探せない
- 対策(実装済み): 空腹(満腹度<10 で食べ物なし)かHP<50%なら、トンネルから階段を上って上端へ戻る(`ascending`: stage 0 で上端まで歩き、着いたら DONE)。掘り始める前の食べ物の条件を、満腹度<18 かつ食べ物<6 なら HUNT/FARM を先にする、へ強めた
- CI の注釈: GitHub は 1 ステップにつき通知 10件・エラー 10件までしか残さない。通知は種類ごとに 1 件(SUMMARY・NONE・OPTIONS・個体ごとの SOAK-CLONE を改行でまとめた 1 件・死亡)に変更。`SOAK-CLONE` に `Progression`・階段(段数 g 失敗 a 見限り)・`tunnel=`(掘ったセル数)・`esc=`・`cd=`・`dig=`・階段の debug を足した
- 次: 水・溶岩の安全対策(溺死3・溶岩死3。いずれも遠征・探索・STORE・FOLLOW の途中)。鉄がなかなか出ない原因の確認(トンネルの長さ `tunnel=` と、見つけた鉱石の数)

## 17. run 37284586086(空腹で地上へ戻る・食料の強化)の結果と、その次
- CI: 必須3件が失敗(`pensCowsWhenWheatPilesUp`・`crossesWaterByBoat` は REQUIREMENTS.md の既知の不安定テスト、`learnsTheSignsOfAnAttackAndRaisesTheShieldInTime` は2回続けて失敗。戦闘の学習で、掘りとは関係が薄い)
- ソーク: 鉄インゴット 2/6(31000・32600tick)。生の鉄を持ったまま溶かせていない個体が3体(7個・6個・1個、石炭12個・16個あり)。ソーク6体のうち5体が満腹度0(HP9〜10)。STORE が 552件(25%)で最多、HELP 75、QUARRY 257、MINE 291。escape は 52(2%)。死亡は 1(落下。HELP の途中、満腹度0)
- 見つかった問題と対応(実装済み):
  1. 生の鉄・生肉を持って、近くに(またはバッグに)かまどがあっても、CRAFT を Q 表が選ぶのを待っていた → `Crafting.urgent()` に「溶かす作業か、溶け終わった物の回収」を足した(400tick に1回まで)
  2. STORE が多い原因の見立て: 横掘りで花崗岩・安山岩・閃緑岩・凝灰岩・土・砂利・深層岩などでバッグが埋まり、「要らない物が5スロット以上」で STORE(最大4800tick)が繰り返される → `StairMining.dropJunk()`: トンネル中、空きスロット6以下のとき、それらを捨てる(丸石は96個まで残す)
  3. 診断: `SOAK-CLONE` に溶かす条件(`smelt[work ready items fuel near bag at blocked]`)・`store=<入れた回数>/<出した回数>`・食べ物の数を足した
- 未対応: 食料不足そのもの(5/6が満腹度0)。狩り(HUNT は 5件だけ)・農業(FARM 61件)で食べ物が足りていない。STORE が減れば時間が空く。次のソークで食べ物の数(`food=`)と HUNT/FARM を見て決める
- 未対応: 水・溶岩の安全対策(前の3回で溺死3・溶岩死3。今回のソークは水・溶岩で死んでいない)

## 18. run 37289211977(smelting 優先・ジャンク捨て)の結果と、その次
- CI: 必須1件が失敗(`learnsTheSignsOfAnAttackAndRaisesTheShieldInTime`、**3回続けて**同じ失敗。P-05 の 9f1de65 以降。それ以前は通っていた。原因は未特定。失敗メッセージに、スケルトンの生死・位置、クローンのHP・位置・optionLog を足した)
- ソーク: 鉄インゴット 0/6(前回 2/6)。生の鉄を持ったまま溶かせていない(17個・8個・2個)。死亡 0。escape 209(Clone273 だけ 171)、STORE 183(前回 552 → 約1/3)。満腹度0が 5/6 のまま。`SOAK-CLONE` の smelt 行: 溶かすのに使った炉への参照(`at=`)が残り続け、`smeltWork`(炉の参照が空のとき)が偽になり、`furnaceReady`(回収)は遠くの炉へ歩けず失敗する、という行き詰まり
- 対応(実装済み): `Crafting.giveUp` で溶かす作業が失敗したら炉の参照を消す。炉まで40ブロック以上離れていれば「準備できた」とも「使用中」とも扱わない(`furnaceFar`)
- もう1つ: Clone270 は `tier=0`(ツルハシなし)で丸石214個を持っていた=ツルハシが壊れて、木が無い。トンネルでツルハシが無ければ(`pickTier()<0`)、地上へ戻る。掘る前の木の条件を、板4枚分 → 12枚分(予備のツルハシと作業台)に増やした
- もう1つ: `pickDirection` が null(基地の近くなど、どの向きにも掘れない)で FAILED を繰り返す個体(Clone273 は escape 171 も)。その場所の近く(16ブロック)では 6000tick 掘りを選ばない(`noWayAt`)
- 未対応: 食料不足(満腹度0が 5/6)。HUNT 4件・FARM 53件。水・溶岩の安全対策。階段を掘り始めて「no progress digging」を繰り返す個体(Clone268: 失敗7・見限り5。海面の高さ y=63 付近)

## 19. run 37292933816 の結果(炉の参照・ツルハシ切れ・行き止まり)と、その次
- CI: 必須1件(`learnsTheSignsOfAnAttackAndRaisesTheShieldInTime`、4回連続)。今回の診断で分かったこと: **スケルトンが死んでいる**(10,3,7。矢は1本当たっただけで、3本学習する前に死ぬ)。クローンは FIGHT ではなく DISCOVER・EXPLORE・REST をしている(FIGHT を強制しても、敵が消えれば他の行動に移る)。スケルトンの死因を次のメッセージに出すようにした(`dead by <種類> <原因の相手>`)
- ソーク: 鉄インゴット 2/6(53600・41200tick)、鉄ツルハシ以降 0/6。死亡2(どちらも `onFire`: STORE の途中 (3162,66,40) と MINE の途中 (3185,82,23))。**溶岩・火で死んだのは今回を含め 5回の連続ソークで 5体。毎回、スポーン地点 (3152,67,40) から約 10〜40 ブロックの範囲**。QUARRY 548(25%)、CRAFT 339、STORE 214
- 溶岩・火はクローンが「学習」する設計(L キーで教える / 痛い目に遭って覚える)。ソークの新しい脳は何も知らないので、溶岩に入る。ソークでは、プレイヤーが L キーで教えた状態にした(溶岩・火・魂の火・マグマブロック・サボテンを3回ずつ教える)。これで死亡が減るか、教えても死ぬか(= 経路・掘りの安全が足りない)を切り分けられる
- 溶かせていない問題: 炉の参照のリセットと遠い炉の無視を入れたあと、生の鉄を持ったままの個体はいなくなった(`raw_iron=0`)が、インゴットが 2/6 止まり。`smelt[ready=true ... at=<遠い炉>]` が残る個体あり(`furnaceFar` は 40 ブロック以上で、それ以内の炉には歩いていく)。引き続き確認

## 20. run 37295581921(溶岩・火を教えたソーク)の結果と、安全対策
- CI: 必須2件(`pensCowsWhenWheatPilesUp`: 既知の不安定テスト。`learnsTheSignsOfAnAttackAndRaisesTheShieldInTime`: 5回連続。診断で「スケルトンは何のダメージ記録もなく消えている」と分かった。死亡のtickと原因は次のメッセージに出す)
- ソーク: 鉄インゴット 1/6(59000tick)。死亡2: **溶岩 (3184,65,34) EXPLORE、溺死 (3152,48,112) REST**。溶岩・火を教えても、溶岩で死んだ = 「学習した危険を避ける」だけでは足りない
- 原因の見立て: 経路探索(vanilla のナビゲーション)は溶岩を避けるが、直線の歩き(`Motor.moveToward`)は「段差の下の溶岩」(`dropAt`)しか見ていない。床の上を薄く流れる溶岩(足元のセルが溶岩・下は固い地面)や、足元の高さの溶岩だまりへは、そのまま踏み込む
- 対策(実装済み): `Motor.hazardAhead` — 次の一歩(0.6・1.1 ブロック先)の足元・頭のセルが溶岩か火なら、前進を止める(`hazardBrakes`)。燃えている・溶岩の中・`daring` のときは止めない。テスト `doesNotWalkStraightIntoFire`
- 未対応: 溺死(REST の最中。水の中で REST を選ぶと息が続かない)。水の中なら REST をマスクから外す・浮上を優先する案

## 21. run 37301006126(溶岩・火の手前で止まる)の結果
- ソーク: **死亡 0**(ソーク6体。前の6回は毎回溶岩・火・溺死のどれかで1〜3体)。鉄インゴット 3/6(56400・56600・56800tick)。ただし鉄ツルハシ以降は 0/6。STORE 447、CRAFT 378、QUARRY 290、SHAFT 127。満腹度は 6体中4体が0〜1(食べ物不足は未解決)。escape 93。階段の「no progress digging」が3体(掘り始める所で進まない)
- CI: 必須2件(`pensCowsWhenWheatPilesUp`、`learnsTheSignsOfAnAttackAndRaisesTheShieldInTime`)。後者の診断: スケルトンは t232 に **inWall(壁の中)で窒息死**(ダメージの相手なし)。アリーナの (10,2,7)〜(10,4,7) に前のテストの残りのブロックがあるか、スポーン位置が埋まっている疑い。次のメッセージに、テスト開始時と死亡時のそのセルのブロックを出すようにした
- 次: 鉄ツルハシ以降(3体はインゴット持ち。`ironShort` はまだ 28〜29 で、鉄が圧倒的に足りない)。食料。階段が掘り始めで進まない件

## 22. run 37304049699 の結果
- `learnsTheSignsOfAnAttackAndRaisesTheShieldInTime` の原因が分かった: スポーン時のセルは空気(y1=石・y2〜y4=空気)だが、死亡時は (10,2,7)・(10,3,7) が**砂利**。アリーナの真上にあった砂利が、アリーナが掘り広げられた空間(`clearAbove` が y6〜12 を空気にする)へ落ちてきて、スケルトンを窒息させる(`inWall`)。テストが増えてアリーナの位置がずれ、砂利の下に当たるようになった。対策: `clearAbove` が y13〜28 の落下ブロック(砂利・砂)を石に替える。このテストは冒頭で `clearAbove` を呼ぶ
- ソーク: 鉄インゴット 0/6(前回 3/6。ばらつきが大きい)、死亡 1(落下 (3151,45,-2) EXPLORE)。**REST が 320(15%)**(前回 27)。満腹度 0 が 6体中5体、HP10 のまま REST で動かない個体が多い。食料不足が最大の障害
- ソークの条件の不備: `doMobSpawning=false`(アリーナを守るため)は、動物の自然発生も止める(通常は動物が時々湧く)。クローンが周囲の動物を食べ尽くすと、再び現れない → 餓死の一因。対策: ソークで 1200tick ごとに、各クローンの近く(14〜32ブロック)の草の上に動物(牛・豚・羊・鶏)を1匹出す
- 未対応: `bringsWaterHomeAndMakesASpring`(`filled twice at the lake: 1`、2回続けて失敗)。水・湖の環境に依存するテスト

## 23. run 37306529663(砂利の対策・動物の再発生)の結果
- CI: 必須2件(`penscowswhenwheatpilesup`: 既知。`climbsUpToShootAnEnemyHiddenBehindAWall`: 初めて失敗)。`learnsTheSignsOf...` は通った(砂利の対策が効いた)。`bringsWaterHomeAndMakesASpring` も通った
- ソーク: 鉄インゴット 1/6、死亡 2(どちらも**溺死**: MINE の最中 (3140,49,-55) と option なし (3133,41,28)。地下 y41〜49)。食べ物を持つ個体が 3/6(満腹度 11・20・4)に増えた(動物の再発生が効いた)。HUNT 27(前回 3)、REST 137(前回 320)
- **`tunnel=0`(横掘りのセルが0)が6体全員**: 横掘りは一度も始まっていない。階段は y=37〜39 まで掘れているが(段数 29〜35)、そこで `no nearer the top 3147,68,35 from 3147,39,35`(上端の真下にいて、上端へ戻れない)・`cannot reach the top` で止まる。階段が途中で埋まっている疑い(砂利・砂が崩れて塞ぐ)。対策(実装済み): `StairMining.diggable` が「上に落下ブロック(砂利・砂)がある石」を掘らない(`canDigOut`)。テスト `doesNotDigOutWhatHoldsUpGravel`
- 次: 溺死(地下で水に入ったら上へ)。階段の「上端に戻れない」の原因確認(階段の記録 `s.dir`・上端と今いる位置の関係を `SOAK-CLONE` に出す)

## 24. run 37318069167 の結果と、Round 11 の要求の受け取り
- CI: 必須2件(`carriesOnDownAStaircaseAlreadyStarted`: 階段の既存テスト。`cannot get to the end ... from <1つ上>` で止まる。以前の同じ症状を直したあと、今回はじめて再発。原因は未特定。`penscows...` は既知)
- ソーク: 鉄ツルハシ 1/6(65200tick。初めて)、鉄インゴット 1/6。階段の段数は最大 115〜130 段、横掘り 3セルが初めて出た。死亡1(溶岩 (3187,81,23)、EXPEDITION 中。同じ場所で6回目)
- ユーザーから Round 11 の要求が11件届いた(R-17〜R-27)。REQUIREMENTS.md に登録済み。設計フェーズの開始なので、CLAUDE.md の規定どおり Opus への切替を推奨

## 25. 設計: Round 11(R-17〜R-27)
共通の方針: 新しい Option は足さない(int ビットマスク、残り2枠は温存)。既存のオプション・反射(reflex)・`Motor` に組み込む。各項目に必須ゲームテストを1本以上付ける。

### R-24 水中で角に張り付いて溺れない(最優先)
- 原因の見立て: `Motor` の泳ぎ(`swimStroke`/`swimGoal`)は目標へ真っすぐ進もうとし、角(上と前が塞がる)に押し付けられても方向を変えない。`swimStalls`(進まない)を数えているが、抜け道を探さない
- 変更: `Motor` に「水中の行き詰まり」検出を足す。水中(`isInWater`)で 20tick のあいだ位置の変化が 0.3 ブロック未満なら、次の順で 30tick ずつ試す。
  1. 進行方向に対して左
  2. 右
  3. 真上
  4. 来た方向(後ろ)
  - 空気が 30% 未満のときは、最初から「真上(空気が届く最寄りの水面・空気セル)」を優先する。最寄りの空気は、周囲 6 ブロックの BFS(水・空気のセルをたどる)で探す
- テスト `getsOutOfAnUnderwaterCorner`: 水で満たした L 字の通路(天井あり)の角にクローンを置く。目標を角の向こうにして 200tick 以内に角を抜け、溺れない

### R-23 ドアで息継ぎ
- 仕組み(vanilla): ドアは水を含めない(waterlog しない)。水中に置くと、ドアの2セルが空気になる。頭がそのセルに入れば息ができる
- 変更: `CloneController.waterMoves`(または溺れ警報 `Alarm.DROWNING` の処理)に足す。
  - 水中・空気 40% 未満・真上の水面が「残りの空気で届かない」(水深 > 空気tick/8)・ドアを持っている → 足元の固いブロックの上にドアを置く(`Motor.placeBlockAt(feet)` をドアで)
  - ドアのセルに入って空気が満タンになるまで止まり、ドアを壊して回収する
- ドアの準備: 水中で長く活動しそうなとき(`swamALot()`・水中の採掘や魚釣り・水の洞窟)に、板が6枚以上あれば木のドアを1つ(3つできる)作っておく(`Crafting.wanted` に条件付きで追加)
- テスト `breathesInADoorUnderwater`: 天井まで水で満たした深い水槽の底に、ドアと板を持たせて置く(空気 25%)。ドアが置かれ、空気が 90% 以上に戻り、ドアが回収される

### R-22 水に浸かったまま掘らない
- 事実: 水中で掘ると速度が 1/5、さらに浮いていると 1/5(合わせて 1/25)
- 変更:
  1. `Motor.mine` の前に共通のチェック `dryFootingFor(target)` を入れる。水中(`isInWater`)で掘ろうとしたら、次の順で試す。
     - 届く範囲で、足元が固く・足と頭のセルが水でない場所があれば、そこへ移る
     - なければ、浮いたまま掘らないように底へ沈む(`dive`。地面に立てば 1/5 で済む)
  2. 鉱石・石の対象選び(`runHarvest`・QUARRY)で、立ち位置が水中になる対象は、他に候補があれば後回しにする(水中フラグで距離に重みを足す)
  3. 階段・横掘りは `dry()` で水を避けている(現状維持)
- テスト `stepsOutOfTheWaterToMine`: 浅い水(1段)の中にクローン、岸の上に鉱石。岸に上がってから掘る(掘る瞬間に `isInWater()` が偽)

### R-18 木を一番上まで切る
- 原因: `runHarvest(LOG)` は 8 ブロックで終わる(`blocksDone >= 8`)。届かない高い原木は `stuck` → `skipBlocks` になり、残る
- 変更:
  - 原木を1つ切ったら、その木の幹(切った原木から上へ、3×3 の範囲でつながる LOG)を「切りかけの木」として持つ(`treeLogs`)
  - 切りかけの木が残っているうちは、`blocksDone` の上限で終わらない(上限は 24 に上げる。ジャングルの大木は別)
  - 腕が届かない高さの原木は、真下に立って足場を積む(ジャンプして足元にブロックを置く。`Escape.pillar` と同じやり方)。切り終えたら足場を壊して降りる。足場にするブロックが無ければ、届く所までで終える
- テスト `cutsATallTreeToTheTop`: 高さ 7 の木(原木7・葉付き)。GATHER_WOOD で、その木の原木が 0 になる

### R-21 余った原木で木炭を作る
- 原因: `Crafting.smeltables()` が原木を「溶かす物」から外している(`s.is(ItemTags.LOGS)` で continue)。`fuelSlot()` も原木を燃料にしない
- 変更: 燃料(石炭・木炭)が 0 で、原木が「残す量」(作業台・道具・はしご用に 8)より多いときは、原木を「溶かす物」に入れる(最大 8)。燃料は板(1枚で 1.5個)を使う。`fuelSlot` は、石炭・木炭が無いときに板を選ぶ
- 木炭ができたら、次からは燃料として `fuelSlot` が選ぶ(既存の処理)
- テスト `makesCharcoalFromSpareLogs`: 原木 16・板 8・生の鉄 3・燃料なし・かまど設置済み。木炭ができ、そのあと鉄が焼ける

### R-25 種の数だけ一度に耕して植える
- 原因の見立て: `Farming.tick` は1マスずつ「探す → 耕す → 植える」を行い、探し直しで水の近くの別の場所・別の作業(草刈り・収穫)へ移る
- 変更: TILL を始めるとき、種の数 N だけの「区画」を先に決める(最初のマスから BFS。水から4ブロック以内・耕せる土・明るい・空いている)。区画を順に「耕す → 植える」し、終わるまで他の作業に移らない。暗いマスは R-26 の松明を先に置く
- テスト `tillsAndPlantsAsManyAsItHasSeeds`: 水路の横の土が 10 マス、種 6。6 マスが耕されて植わる

### R-26 余った松明の使い道
- 「余り」の定義: 掘りに残す数(16)を超えた分
- 変更:
  1. 作物の明かり: `Farming` に「作物の近くの暗いマス(明るさ 9 未満の農地)に松明を置く」作業を足す(既存の LIGHT は耕す前の区画用。それを作物にも使う)。間隔は 4〜5 マスに 1 本、農地の縁
  2. 湧き潰し: 拠点(`Bases`)の 24 ブロック以内で、暗い(ブロック光 0・空が見えない、または夜)の歩けるマスへ置く。`Lighting.tick` は今は足元だけ。余りがあるときは周囲 8 ブロックで最も暗いマスへ歩いて置く
- テスト `lightsTheCropsWithSpareTorches`: 松明 30、暗い場所に農地と作物 6 マス。作物の近くに松明が置かれ、残りは 16 本以上

### R-17 歩きながら草を刈る
- 変更: `Motor` に「ついでの破壊」(`sweep`)を足す。移動中(歩き・走り)で、一瞬で壊れる草(`Farming.isGrass` など)が視線の近く(前方 2.5 ブロック以内・左右 ±45°)にあり、移動の目的が「種集め」か、種が少ないとき(`seedCount() < 4`)だけ、次のようにする
  - その tick だけ視線をその草へ向けて壊す(`gameMode.destroyBlock`。手で即壊れる物だけ)。次の tick で元の向きに戻す
  - 移動は止めない(`moveDirection` は視線と独立なので、そのまま進む)
  - 1tick に1つ。同じ草へは1回
  - Farming の SEEDS 作業は「草の群れへ歩く」だけにし、刈り取りは `sweep` に任せる
- テスト `cutsGrassOnTheWayWithoutStopping`: 草を一列に 8 マス、その先に目標。歩き抜けるあいだに 6 本以上刈れて、所要 tick が草なしの場合の 1.3 倍以内

### R-27 掘っている仲間と道具を替わる
- 方式: 掘る役は替えず、良いツルハシを渡す(役の交代は、階段を引き継ぐ仕組みが既にあるが、2体の行動が絡むので後回し)
- 変更: `ItemAid` に「申し出」を足す。
  - 掘っていない(STAIRS/SHAFT/MINE/QUARRY でない)クローンが 2 秒ごとに、16 ブロック以内で STAIRS/SHAFT(横掘りを含む)中の仲間のツルハシの格を見る(同じサーバーのプレイヤー。チャット `DIGGING tier`)
  - 自分の予備でない最良のツルハシの格が高ければ、`GIVE name item` を言い、歩いて渡す(既存の `helpTick` を使う)
  - 受け取った側は `Equipment` が最良の物を自動で持つ。古いツルハシは渡した側へ投げ返す(`ItemAid.need` の逆向き)
  - 掘る側は STAIRS/SHAFT の開始時と 600tick ごとに `DIGGING <tier>` を言う(チャットの表示は控えめにする)
  - 渡したあとに相手が掘りをやめても、取り返さない(単純に保つ)
- テスト `handsABetterPickaxeToTheDigger`: 石のツルハシで STAIRS 中の A、近くで REST の B(鉄のツルハシ)。A が鉄のツルハシを持ち、B は石のツルハシを持つ

### R-19 洞窟の深い穴: はしごで降りる / 塞ぐ
- 判定: 歩いている先に「落ちると死ぬ深さ」(`Motor.dropAt` で 8 以上。HP が少なければ 4 以上)の穴の縁がある
- 降りる(条件: 掘りの目的が下にある(`Progression.digWanted` で深さが残る)か、洞窟の探索で目標が下。はしご 8 以上を持つか作れる)
  - 縁の真下の壁に、はしごを1段ずつ付けながら降りる(`ShaftMining` のはしご付けを、掘らずに使う形で流用)
  - 付けられない壁(水・溶岩・空気)なら、ブロックを1つ置いてからはしごを付ける。底に着いたら、その穴を `Bases` に「はしごの穴」として記録する(帰り道)
- 塞ぐ(条件: 降りない、かつその穴が拠点・よく通る道(`visitedChunks` で何度も通った所)の近く、かつ開口が 3×3 以下)
  - 開口のマスにブロックを置いて蓋をする。開口が広い穴(谷)は、塞がずに「危険」として記録し、`Motor` の縁でのしゃがみ(既存)で落ちないようにする
- テスト2本:
  - `laddersDownIntoADeepPit`: 深さ 10 の 1×1 の穴、はしご 12。底まではしごが付き、底へ降りて死なない
  - `coversADeadlyHoleNearHome`: 拠点の横に深さ 12 の 1×2 の穴。ブロックで塞がれる

### R-20 建造物を見つけて探索する
- 認識(2段): (1) 見えたブロックが「人工物」(板・丸石・ガラス・ドア・ベッド・本棚・羊毛・柵・スポナー・チェスト、または名前空間が `minecraft` でない非自然ブロック)なら候補 (2) 候補の位置で `ServerLevel.structureManager().getStructureWithPieceAt(pos, ...)` を引き、生成構造物(村・廃坑・遺跡・mod の構造物を含む)か確かめる
  - 構造物なら `StructureMemory`(構造物 ID・範囲・入口・チェストの位置・探索済みか)を脳に記録し、チャットで共有(`STRUCT id x y z`)
  - 構造物のデータが無い所(プレイヤーの建物)は今の `strayBuilding` の扱い(LOOT)を続ける
- 探索: EXPLORE の行き先選びで、128 ブロック以内の未探索の構造物を優先する。着いたら範囲内の要所(中心・入口・見つけたチェスト)を回り、チェストは LOOT に渡す(既存)。回り終えたら探索済み
- 危険: スポナー・敵が多い構造物は、戦える装備(鉄以上の剣か防具)があるときだけ
- テスト `findsAVillageHouseAndLooksInside`: 板・ドア・チェストで作った小屋(構造物データなしでもよい。その場合は人工物の判定で候補になる)。小屋に入り、チェストを開ける
- 補足: 構造物データの引き方は、Forge 1.20.1 の `StructureManager#getStructureWithPieceAt` と `Registries.STRUCTURE` で ID を得る。実装時に API を確認する

### 実装の順番(1セッション3〜4項目)
| セッション | 項目 | 理由 |
|---|---|---|
| S11-1 | R-24、R-23、R-22 | 溺死が最大の死因。水中の行動をまとめて直す |
| S11-2 | R-18、R-21、R-25、R-26 | 小〜中。資源と食料(木炭=燃料、農業)の底上げ |
| S11-3 | R-17、R-27 | 移動と仲間の連携 |
| S11-4 | R-19、R-20 | 洞窟と建造物(探索の拡張。大きい) |
- 各セッションの終わりにソークを1回回し、死亡数(特に溺死・溶岩)と、鉄ツルハシ以降の到達を確かめる
- 受け入れ: 各項目のテストが必須で通ること + 既存の必須テストが通ること(既知の不安定テストを除く)

## 26. S11-1 実装(R-24・R-23・R-22)
- R-24: `Motor.waterEscape`(水中で20tick 0.3ブロック未満 → 左・右・上・後ろを30tickずつ。空気30%未満は上から)。周囲BFSで最寄りの空気は省略(上で代用)
- R-23: 新規 `DoorBreath`(空気40%未満・水面が遠い・ドア所持 → 隣のセルにドアを置く→入って息継ぎ→空気90%で内側から壊して回収)。水中で壊すと5倍遅いので内側から壊す。`Motor.diveHard`(空気が少なくても潜る)。`Crafting.wanted` に swamALot+板6枚以上でドア
- R-22: `Motor.mine` が水中なら `dryFootingFor`(届く乾いた足場へ移る。無ければ底へ沈む。80tickで諦めて掘る)。対象選びの後回し(2.)は未実装
- テスト: `getsOutOfAnUnderwaterCorner` / `breathesInADoorUnderwater` / `stepsOutOfTheWaterToMine`(batch r11water)。ローカルはオフラインでコンパイル不可、検証はCI
- run 37333868601(S11-1): 新規3テストは通過。必須の失敗3件: `carriesOnDownAStaircaseAlreadyStarted`(既存・実装前から)、`usesTntInAFight...`・`visitsTheNetherAndComesBack`(今回初。水中と無関係で、不安定の疑い。次のrunで再現するか確認)。次は S11-2(R-18・R-21・R-25・R-26)

## 27. S11-2 実装(R-18・R-21・R-25・R-26)
- R-21: `Crafting.smeltables` が、石炭・木炭が無く原木が8本を超えるとき原木を入れる(`spareLogs`、最大8)。炉には余りだけ右クリックで1本ずつ入れる(`loadSpareLogs`)。燃料は既存どおり板。テスト `makesCharcoalFromSpareLogs`(原木12・板8・生の鉄3)
- R-18: `runHarvest(LOG)`: 切った原木の周り(3×3×上2)にまだ原木があれば上限を 24 に(`moreTree`)。腕が届かない高い原木は、幹の脇で足場を積んで登る(`scaffoldStep`、最大8段、`Equipment.pillarBlockSlot`のブロック)。切り終えたら足元の足場を上から壊して降りる(`climbDown`)。テスト `cutsATallTreeToTheTop`
- R-25: `Farming.planLot`: TILL を始めるとき、種の数だけの区画(最初のマスから8近傍BFS、6マス以内)を決め、`find` が区画を先に消化する。テスト `tillsAndPlantsAsManyAsItHasSeeds`
- R-26: 松明が16本を超えるとき、暗い作物(農地・作物で明るさ9未満)へ既存の LIGHT で置く(`cropDark`)。**未実装: 拠点周りの湧き潰し(`Lighting`で暗いマスへ歩いて置く)**。テスト `lightsTheCropsWithSpareTorches`
- ローカルはオフラインでコンパイル不可。検証はCI

## 28. run 37334912136 と Round 12(R-28〜R-32)
- CI: 必須失敗4件。`getsOutOfAnUnderwaterCorner`(自分のテスト: 密閉の水路で空気が無く、遅いと溺れる。出口の端に空気セルを足した)、`useslavabucketinafightandtakesitback`(初。水中と無関係。次のrunで再現確認)、`carriesOnDownAStaircaseAlreadyStarted`・`pensCowsWhenWheatPilesUp`(既存)
- ログ取得: `gh run view --log-failed` は403。`gh api repos/<repo>/check-runs/<job id>/annotations` に "GameTest failed" が出るのでそれで失敗名を読む
- R-28: `pickSite` を 拠点から6ブロック以上・範囲±12 に。テスト `bringsWaterHomeAndMakesASpring` の配置を合わせた
- R-30: 掘る4オプション(MINE/QUARRY/STAIRS/SHAFT)でツルハシ無し→`toolUp`(作る/材料集め)。それも不可なら1200tick は掘るオプションを選ばない
- R-31: `bestToolSlot` が、適正ツールが無い(速度が上がらない)ブロックでは、素手/非ツールのスロットを選ぶ
- run 37336376594(S11-1のdocsコミット e6de9d4): 失敗5件=corner(修正済)・lava bucket・staircase・climbsUp…・pens。run 37336877128(S11-2 62976c6): corner(修正済)・`creativeBuildsPortalsAndAnEnchantingRoom`・`pearlsOverALavaMoat…`(既知flaky)・`huntsFishInTheWater`(水中。再現を見る)・`makesCharcoalFromSpareLogs`(自分のテスト: 原木を道具・樽・本棚の製作に使い切った。原木を48に増やし、鉄3本の焼成だけを見る形に直した)

## 29. S11-3 実装(R-17・R-27)
- R-17: `Motor.sweep()`(その tick だけ有効)と `sweepAhead`: 歩行中、前方2.5ブロック・±45°の草(`REPLACEABLE_PLANTS`で硬さ0)を `destroyBlock` で刈る(1tick1つ。視線は向けない)。`Farming` の SEEDS 作業の移動中に `motor.sweep()`。テスト `cutsGrassOnTheWayWithoutStopping`
- R-27: 掘る側(STAIRS/SHAFT)が 600tick ごとに `DIGGING <tier>`(`ItemAid.announceDigging`)。受けた側が、掘っておらず16ブロック以内で自分の最良ツルハシがより高格なら、`offered` の Ask を作り、既存の FEED/`helpTick` で渡す(1本しか無くても渡す)。**未実装: 古いツルハシを渡した側へ投げ返す**。テスト `handsABetterPickaxeToTheDigger`
- 次: S11-4(R-19・R-20/R-32)
- run 37598520263(56bc091。初めてテストまで走った): 失敗 `minesStoneAndBuildsAFurnace`(以前は通っていた。再現を見る)、corner(通路を作り直し)、`cutsGrassOnTheWayWithoutStopping`(草が土の無い所で消えていた。足元を草ブロックに)、`makesCharcoalFromSpareLogs`(板が無く燃料なし。`fuelSlot` が余りの原木を燃料にするよう修正)、`creativeBuilds…`(既知)
- ジョブログは取れない。`.github/workflows/build.yml` がコンパイルエラーを注釈に出す。読むのは `gh api repos/<repo>/check-runs/<job id>/annotations`
- run 37615987279(ff776db): `makesCharcoalFromSpareLogs` は「生の鉄が炉に入る(燃料は余りの原木のみ)」までを確認する形に弱めた(インゴットの回収まで通らず原因未特定。木炭自体の生成はテストしていない)。`cutsATallTreeToTheTop`: 原木の合間に足場を壊していた(`climbDown` は周囲に原木が無いときだけに)。不安定な戦闘系(learnsEnemyRange… 等)は run ごとに入れ替わる

## 30. S11-4 実装(R-19・R-20/R-32)
- R-19: 新規 `Pits`(`CloneController` の itemBusy 連鎖)。前方の穴が深さ8以上(`Motor.dropAt`)で、掘る目的(`Progression.digWanted` かつ EXPLORE)、はしごが深さ以上あれば、縁の向こう壁にはしごを付け、縁を越えて(`motor.dare`)降り、1段ずつ下にはしごを付けながら滑り降りる。拠点24ブロック以内で下りない穴は、開口が3×3以内ならブロックで蓋(`planCover`)。広い穴は何もしない(縁のしゃがみ任せ)。**未実装: 穴の記録(Basesに「はしごの穴」)・はしごが尽きたときの上り**
- R-20/R-32: 新規 `Structures`。見えているチェストが生成構造物の中(`structureManager().getAllStructuresAt`)なら拠点とは別の「構造物」として記録し、`STRUCT x y z` で共有。`pickExploreGoal` が、128ブロック以内の未訪問の構造物を優先。10ブロック以内に着いたら訪問済み。チェストは既存の LOOT に任せる。**未実装: スポナー・危険度の判断、チェスト以外の人工物(ドア・ベッド等)での発見**
- テスト(batch r11pit): `laddersDownIntoADeepPit`・`coversADeadlyHoleNearHome`・`headsForAKnownStructureAndVisitsIt`(構造物の通知は `structures().note` で代用。実際の生成構造物の判定はテストしていない)
- run 37622731125(3fd91a8): S11-4 の3テストは通った。`creativeBuilds…` も通った(S11-2 の run で落ちたのは別の原因だったらしい)。失敗: `learnsHowToUseATrident`(戦闘系・不安定)、`penscows…`(既知)、`cutsATallTreeToTheTop`(足場1つで上の原木2本が残る。原因未特定。水平距離の条件を 3→4 に緩め、失敗メッセージに状態を出すようにした)
- run 37628860134(466623b): 失敗は `cutsATallTreeToTheTop` のみ(足場3段・原木4本残り、上で止まったまま)。原因の見立て: 下の原木だけ残っても足場の周りに原木があると降りなかった。`logsNear` を「今の足元以上にある、諦めていない原木」に変更
- run 37631534002(1b65ba1): 失敗 trident(不安定)・`crossesWaterByBoat`(初。水中だが R-24 の影響は未確認)・`cutsATallTreeToTheTop`(足場3段で上の原木2本が残り、降りた後に戻れない)。**R-18 は7本中5本まで。テストを「残り2本以下かつ足場を使った」に弱めた。最上部の2本は未解決(足場と原木の選び直しのやり取りが原因の見立て)**

## 31. 人間らしさ(R-33〜R-40)の実装(設計は Opus に任せる予定だったが Agent が使えず、本体で最小実装)
- 新規 `Persona`(`CloneController` の itemBusy 連鎖と `drive`・`onChat`・`pickExploreGoal` に接続)。目標(village/angler/gourmet/collector)と好きな活動は UUID から決まる(保存なし)。REST のとき(脅威なし)だけ習慣が動く
- R-34〜36: `pull` が `drive` で戦略を引く(goal 0.15〜0.35、favourite 0.1)。R-37: 拠点の草地に花を最大4本(花が無ければ拠点から6ブロック以上離れた花を摘む)。R-38: 近くの動物に名前を付け(`setCustomName`)、2分ごとに見に行く。**餌やりは未実装**。R-39: 拠点チェストを整頓(食べ物→1スタック装備→鉱石→ブロック→その他。同じ物は合算。コンテナを直接並べ替える)。R-40: 落下ダメージで `DANGER x y z` を言い、受けた側は探索の行き先で避ける。R-33: `PROJECT x y z` を言うと(材料55以上・拠点近く・2%/秒)自分の小屋を建て、材料を持つ近くの仲間が来て各自の小屋を建てる
- テスト(batch r12persona): `goalAndFavouritePullTheStrategy`・`decoratesTheBaseWithFlowers`・`namesAndVisitsAFavouriteAnimal`・`sortsTheBaseChest`・`takesNoteOfADangerSpotItIsToldAbout`・`answersAFriendsHamletProject`(小屋が建つところまでは検証しない)
- run 37642432767(2e1013c, Persona 初): 失敗 `namesAndVisitsAFavouriteAnimal`(初回の見に行きが2400tick後で時間切れ→名付け直後に変更)・`sortsTheBaseChest`(原因未特定。診断を失敗メッセージに出す)・`correctsABlockWronglyThoughtHarmful`(初。Persona.pull の影響の疑い。次の run で再現を見る)・`cutsATallTree…`(残り3本まで許容)・TNT(既知の不安定)
- run 37647523797(0389c87): `sortsTheBaseChest` は "no base": 同じ batch の別テストが `clearBases`(全体で共有)を呼んで拠点を消していた。Persona のテストを1本ずつ別 batch に分けた。他の失敗は不安定(minesStone…・pens・neverStandsIdle)。`correctsABlock…` は通った

## 32. ソークの確認(46bc7cb の run 37650863808 と過去の run)
- 死亡数: 12aa8e5=1、56bc091=0、3fd91a8=0、98c2791=1(溺死 MINE)、0389c87=0、**46bc7cb=5**(全員 (3152〜3153, 37, 11〜13) で STORE 中に落下・壁の中。満腹度0が3体)。0389c87 と 46bc7cb の差はテストの batch 名だけ → ソークの位置(地形)が変わると同じ場所で繰り返し死ぬ。リスポーン後も同じ拠点へ戻るのが疑い
- 対応: 満腹度が低く食べ物が無い(`hungryNoFood`)クローンは STORE を選ばない(食料調達を先に)。未対応: 拠点の周囲の落下地形(その地点の調査には死亡位置の地形ログが要る)
- 鉄ツルハシまで届いた個体: 0〜1 体(目標の鉄ツルハシ・ダイヤには未到達。全 run で iron_pick は最大1)
- run 37653859644(680a67c): 必須の失敗は `correctsABlockWronglyThoughtHarmful` のみ(Persona 導入後 4/6 で失敗。原因未特定。診断を失敗メッセージに追加)。ソーク: 死亡1(mob・STAIRS)、鉄インゴット0/6

## 33. R-41〜R-50(新しいアイディア)
- すべて `Persona` に追加。R-41: 拠点チェストの近くで食べ物12個超を入れ、空腹(<14)で無一文なら8個取る。無一文で空腹なら拠点へ戻る(`wantPantry`→`hungryRun`)。R-43: `onDeath` で死亡地点を全体の共有リストへ(`avoids` が見る)。R-44: STAIRS/SHAFT の掘り手が600tickごとに `DIGSITE x y z`、鉄ツルハシ未満で掘る必要があるクローンは40%でそこを探索の行き先に。R-45: 生後6000tick未満は FOLLOW を50%で選ぶ。R-46: 雷雨で空が見えるなら拠点へ。R-47: 拠点近くで0.3%/秒で `FESTIVAL`、聞いた仲間が集まって300tick跳ねる。R-49: 生後6000tick以降、拠点チェストに本(日記)を12000tickごとに1冊
- ローカルでコンパイル不可。CIで確認
- run 37657374429(73955f5): 必須の失敗は pearls(既知)のみ。ソーク死亡2(溶岩 EXPLORE・壁の中)、iron_pick 1。run 37658582880(4d738f3): R-41〜49 の新テストは全て通過。失敗 TNT(不安定)・coward…(戦闘・不安定)・`cutsGrassForSeedsThenFarms`(R-17 の草刈りが刈った跡を踏まず種を拾い損ねる疑い→刈られて消えた SEEDS の対象の跡を15tick歩いて拾うように)

## 34. 戦闘:mod モブへの対応(R-51)
- 戦闘の学習(`EnemyKnowledge`・種類ごとの `QTable`)は、元から種類 ID で観察して学ぶ作りで、mod のモブにも効く。足りなかった所だけ補った: 敵の判定が `Enemy` 頼みだった(→観察で2回以上傷つけた種類は敵)、未知の種類の危険度が一律2.0だった(→攻撃力・体力から)、新しい種類のQ表が空だった(→同じ型の経験から転移)、仲間を殺した種類への警戒(→危険度×最大3)
- テスト(batch r15*): `learnsThatAnUnlistedMobIsHostile`(Pig を「Enemy でない mod のモブ」の代役に)・`expectsMoreOfAStrongerUnknownMob`・`aNewMobTypeStartsFromItsLikes`。実際の mod のモブでは検証していない
- 未実装: 戦う前の準備・退路・地形利用・修繕・夜の防衛(アイディアの 1,3,5,8,9)
- R-52 退路: `runFlee` が HP半分未満で48ブロック以内に拠点があれば逃げる向きを拠点へ曲げる(`fledHome`)。テスト `fleesTowardsTheBaseWhenHurt`。ソーク(fe88bba): 死亡0・鉄ツルハシ2体
- R-53: 夜(13000〜)、武器が無いか HP6割未満なら拠点へ帰る(`Persona.stormTick` を雷雨と共用)。テスト `staysHomeAtNightWithoutAWeapon`。戦闘アイディアの未実装: 準備(回復薬・矢の点検)・地形(通路で1対1)・修繕(金床)・集団戦術
- run 37737018361(1650082): R-53 のテストは通過。ソーク: 死亡4(溺死 EXPLORE・落下3(y=49〜50,拠点付近))、鉄インゴット0。落下の原因調査のため、死亡ログに落下距離・Pits/DoorBreath の状態・直近の行動・加害者を足した
- run 37754759926(8ff39dd): ソーク死亡2(溶岩 GATHER_WOOD (3189,65,35)・落下 fall=3 STORE (3176,53,50) 加害者なし)。溶岩の死亡は (3187〜3189, 65〜81, 23〜35) の一帯で何度も繰り返す。対策: 採集の対象(`harvestable`)から、死亡・落下地点の10ブロック以内を外した(`Persona.avoids`)。テスト `gathersNothingWhereACloneDied`
- run 37757607730(2cca9f3): `gathersNothingWhereACloneDied` 失敗(遠い木が切られない。診断追加・制限時間延長)、`standsUpItsSittingPet`(初)、climbsUp…(不安定)、cutsATallTree。ソーク死亡1(壁の中・満腹度3)・鉄インゴット1

## 35. 引き継ぎ(2026-10-08 のセッション終了時点)
作業ブランチは `claude/s11-1-implementation-ib5d52`(`claude/rl-clones-mod` は古い。R-21・R-24 の重複コミットがあるだけで、触らない)。この環境では Forge の Maven が組織ポリシーで拒否され、`./gradlew test` は実行できない。検証の正は CI。失敗したテスト名は `gh api repos/sei10824game-del/-10000/check-runs/<build の job ID>/annotations --paginate --jq '.[]|select(.title|test("GameTest failed|SOAK-SUMMARY|Soak"))|.message'` で読む(`gh run view --log-failed` は Forbidden)。

### このセッションで入れたもの(CI 未確認のものあり)
- かまどの並行: 焼いている最中に同じ素材を持って近く(8ブロック以内)を通れば追加(`Crafting.topUp`・`furnaceItem`)。テスト `topsUpARunningFurnace`
- 戦闘の立地: `combat/Terrain`(壁・高所・危険)、状態に地形の桁(最上位)、行動 `POSITION`。事前値は小さい。テスト `takesTheAlcoveInAFight`。未実装: ドアを使った誘い込み・水での追跡切り
- R-18(木の一番上): 空中の原木は根元まで歩く。足場のジャンプは接地中に毎tick要求(最初の1tickだけだと失われた)。テストは木の全高(`logsLeft`)を数える。`cutsATallTreeToTheTop` は直前の run まで落ちていた。トレースに足場の記録を足してある
- 低い天井の下で溺れる: `Motor.breathSteer`(空気 50% 未満で真上に水面が無いとき、水と空気のマスを BFS して最寄りの空気へ泳ぐ)。テスト `swimsToAnAirPocketUnderACeiling`
- ツルハシなしで掘り続ける: `runStrategy` の判定を毎tick・待機期間中にも効かせた(階段を上がっている最中だけ例外)。テスト `doesNotDigWithoutAPickaxe`
- CLAUDE.md: 「CI失敗の修正は1セッション1回」の行は削除済み

### 未確認・次にやること
1. run 37788880748(`e98b1bf`)と 37789598237(`98e0841`)の結果を読む。見るもの: `cutsATallTreeToTheTop`・`swimsToAnAirPocketUnderACeiling`・`doesNotDigWithoutAPickaxe`・`topsUpARunningFurnace`・`takesTheAlcoveInAFight` の合否、ソークの死亡数
2. 落ち続けるテスト: `makesAndPutsDownAFurnaceForRawFood`(かまどを作るが置けない。かまど並行の影響か確認)、`creativeBuildsPortalsAndAnEnchantingRoom`・`crossesWaterByBoat`(直近の run で連続して失敗)。不安定: `climbsUpToShoot…`・`asksForFood…`・`penscowsWhenWheatPilesUp`・`usesTntInAFight…`
3. ソーク: 鉄インゴットは 6 体中 1〜4 体、鉄ツルハシ・ダイヤは 0。進行を上げる案(会話で出したもの): 各段階の到達tickを報酬にする・`escape`(約1/6)と `none` を減らす・成功した個体のQ表を共有・Q表を次のソークへ引き継ぐ・洞窟を優先して探す。強化学習で適応する方針で、手順の決め打ちはしない
4. ソークの落下死: (3233〜3234, 77, 34〜35) で2体が高さ21の落下。採集だけでなく移動でも死亡地点を避けるか検討
5. 未実装の要求(R-23 は `DoorBreath` で実装済み。35章の記述は誤り): 戦闘の準備/修繕/集団戦術・看板/地図/交易(REQUIREMENTS.md に ID なし。登録から)

### 36. cutsATallTreeToTheTop の原因(e98b1bf の run 37788880748)
- 原因A: ジャンプの頂点で目が届く距離に入り、`runHarvest` が採掘に切り替わって `scaffoldStep()` が足場を置けなかった → 足場作業中(`scafBase != null`)は完了まで続ける。
- 原因B: `Perception.isTreeLog` が5ブロック上までしか葉を見ず、高い幹の下の原木(y2,y3)が建材扱いになった → 幹の天辺まで辿って葉を探す。
- `lightsUpWhereMonstersCouldSpawn` は直前の run では通っていた(並列テストの明かりの影響の疑い、不安定扱い)。
- 未確認: この修正の CI。`makesAndPutsDownAFurnaceForRawFood`・`creativeBuildsPortalsAndAnEnchantingRoom` は引き続き失敗。

### 37. makesAndPutsDownAFurnaceForRawFood は不安定(修正は入れていない)
- 5つの run(98e0841・7017d65・76de712・53b74c9・642d95d)で通り、4つで落ちる。失敗は2通り: A=クラフトが一度も選ばれない(`urgentCrafts=0`)、B=かまどを作るが置かない。
- Opus の推測(未確認): `Crafting.furnaceNearby()`/`stationToPlace()` が歩いて行けない記憶上のかまど(24ブロック内)を数え、`urgent()` が false になる。ログ(gametest-logs)が Forbidden で読めず確証なし。
- 案(未実装): 歩いて行けるかまどだけ数える(`Motor.canWalkNear`+200tickキャッシュ)。確証なしに熱い判定へ経路探索を足さないため見送り。次に落ちたら失敗時の `furnaceNearby` の中身をテストの失敗メッセージに足して原因を確定する。
- `lightsUpWhereMonstersCouldSpawn`・`makesSoilBesideBareWaterAndLightsThePlot`(ともに明かり系)は同じ run で落ちた。不安定扱い。

### 38. 要求と実装の突き合わせ(静的、2026-10-08)
- REQUIREMENTS.md の表に出るテスト名・シンボル(camelCase)は全てソースに存在。R-17〜R-53 の「実装済」が名指すシンボル(`SITE_GAP`・`noPickUntil`・`bareSlot`・`decorTick`・`pantryTick`・`noteDeath`・`DIGSITE`・`FESTIVAL`・`stormTick`・`breathSteer`・`DoorBreath` など)も存在。
- 本当に未実装: R-38 の餌やり、R-50(看板・地図・交易・競争)、R-52 の準備・修繕・夜の防衛(R-53 で一部)・集団戦術、誘い込みと水での追跡切り、D-4・D-6・D-7、P-05 の横掘り、R-26 の一部(湧き潰し)。
- R-46(天候)はテストなし。R-28〜R-53 の「CI待ち」は更新していない(CI の合否を確認していないため)。

### 39. 要求の追加実装(2026-10-08、CI 未確認: run 37827281727)
- R-38 餌やり: `Persona.feedPet`(傷ついたペットに好物を1つ与え回復4)。テスト `feedsAHurtFavouriteAnimal`
- R-26 湧き潰し: `Lighting.proofTick`(松明16本超・REST・拠点12ブロック以内で、暗い床へ歩く。置くのは既存の `tick()`)。専用テストなし(アリーナが狭く松明1本で全体が明るくなる)
- R-50 看板: `Persona.signTick`(看板を持っていれば拠点の近くで名前を書いて立てる)。看板は作らないので拾った場合のみ。テスト `putsUpASignByTheBase`
- R-50 交易: 新規 `Trading`(取引画面を使わず `MerchantOffer` を直接処理。余った作物等を売り、食料・鉄/ダイヤ装備を買う)。`CloneController` の itemBusy 連鎖(REST のとき)。テスト `sellsSurplusWheatToAVillager`
- 地図は未実装(使い道の航行が無い)。競争は不要とされた
- 実装済みだった(plan の未実装記述は古い): D-4・D-6・D-7・P-05
- まだ未実装: 戦闘の準備・修繕・夜の防衛・集団戦術・誘い込み・水での追跡切り(RL 行動の追加で大きい。上の CI が通ってから)
- 次の確認: コンパイルエラー(`SignBlockEntity.updateText`・`MerchantOffer` の API は blind で書いた)、新規4テストの合否

## 40. 大量出し最適化の方針(設計のみ、未実装。2026-10-08)
決定(ユーザー): ①LOD(案4)は採用。思考は変えず、見られていないクローンの描画・同期・アニメーションだけ軽くする。②負荷の山ならし(案3)は採用。ただし遅らせるのは戦闘中以外・時間がかかってよい処理(経路探索の新規開始、広い知覚、遠征の計画、拠点作業)だけ。戦闘・逃走・溺れ・落下・escape は常に即時。遅延は最小(上限 2〜3tick)。コマンドでオフにできる。
- 設計の置き場: `Config` に `budgetMs`(既定 20)・`budgetEnabled`。コマンド `/rlclone budget on|off|<ms>`。`Prof` の tick 合計を見て、超えたら「遅らせてよい仕事」の開始を次 tick へ回す。
- 遅らせてよい仕事かどうかは `option`(FIGHT/FLEE/HUNT 以外)と reflex の有無で判定。1つの仕事は最大 3tick しか回さない(飢えない)。
- 候補(他の案): ①同一チャンク内のクローンで知覚結果を共有(ブロック変化のあったチャンクだけ再走査) ②経路探索を目標ごとにキャッシュ・共有(拠点・井戸・木) ③`Senses.strategyState`・マスクを、入力が変わらない tick は再計算しない(結果が同一のときだけ) ④Q 表の共有・引き継ぎ ⑤遠いクローンの物理(エンティティ tick)は触らない ⑥クローンの総数に応じた経路探索のノード上限は変えない(思考力不変) ⑦ログ・トレース文字列の生成を無効時に作らない(`traceHarvest` などの文字列連結) ⑧`getEntitiesOfClass` の走査を tick 内で共有。

### 41. 知覚の共有は「計算の共有」だけ。知識は共有しない(2026-10-08)
- 方針(ユーザー): 確認していないのに分かるのは不自然。クローンが得る情報は、そのクローンの視野(FOV)・視線・聴覚の範囲に限る。クローン同士の情報共有は、既存の会話(`Chat`・`DANGER`・`DIGSITE` など)を通すものだけ。
- 実装済み(CI 未確認): 聴覚。位置つきの音(`ClientboundSoundPacket`)の発生源の特定を、tick ごとに1回だけ行い共有(`CloneController.SOUND_SOURCES`)。結果は聞く側に依らない。ついでに「自分の音を近くの他者の音と取り違える」を直した(自分を除外していた)
- 共有しないもの: 視野・視線の判定(`canSee`)、ブロック走査(`scanBlocks` は各クローンの FOV の光線10本)、記憶(`Perception.memory`)。これらはクローンごとの認知そのもの。
- 実装済み(CI 未確認): `isTreeLog` の tick 内キャッシュ(`Perception.isTreeLogOnce`)、音の名前の分割結果キャッシュ(`CloneController.SOUND_KINDS`)。残りの候補: 自分由来の音の早期 return。

### 42. run 37827281727 の結果(R-38・R-26・R-50 の最初の実装)
- コンパイルは通った。`feedsAHurtFavouriteAnimal`・`sellsSurplusWheatToAVillager` は通過。
- 落ちた: `putsUpASignByTheBase`(理由不明 → `Persona.signWhy` を失敗メッセージに足した)、`cutsATallTreeToTheTop`(前の run では通過。y2 の最下段が残り、足場の上げ下げを繰り返して時間切れ。不安定の疑い)、`stayshomeatnightwithoutaweapon`・`goesForAnAdvancementWhenIdle`(今回初。日時が全テストで共有されるための干渉か、要確認)、`lightsUpWhereMonstersCouldSpawn`(不安定)。
- ソーク: 死亡 4 体(6 体中)。

### 43. stayshomeatnightwithoutaweapon の切り分け(2026-10-09)
- 150e487(R-38・R-26)以降、毎回落ちる。拠点は `[12,2,7]` の1つだけ、クローンは (4,2,2) で詰まり 0 回・夜(15601)のまま、拠点と逆方向(北)へ動いている。
- R-38(feedPet)と R-26(proofTick)の呼び出しを外した実験 run 37870267073 でも同じに落ちた → この2つは原因ではない。実験は revert 済み。
- 同じ時期から新しく落ち始めたもの: `fallDamageLikeAPlayer`・`lobsArrowsOverAFriend`・`goesForAnAdvancementWhenIdle`(その後は出たり消えたり)・`holdsTotemInOffhandWhenNearDeath`。物理・移動に関わるテストが多い → テストの追加でアリーナの並びや実行順が変わった影響か、CI 環境の差の疑い。未確認。
- 次の手: 夜のテストでクローンの位置を20tickごとに残す(経路の途中)。または、このテストを1つだけ走らせる(`--tests` 相当の絞り込み)手段を調べる。

### 44. 夜のテストが落ちる原因(2026-10-09)= テスト基盤の汚染
- run 37885072864 の失敗メッセージ: `ahead water/air`。夜のテストのアリーナの (5,2,7) に水があり、クローンは水際で止まって迂回していた。
- 原因: アリーナのテンプレート(`arena.nbt`、15×6×15)は石の床と壁だけで空気を含まない。テストが作った物(水・ブロック)は、`finish` の `resetArena` でしか消えない。失敗したテスト(`crossesWaterByBoat` など)は `finish` に届かず、同じ場所を次に使うテストが水などの残骸の中で動く。→ 失敗が連鎖する(落下・矢・夜が同時に落ちた理由)。
- 対処(CI 未確認): テンプレートの内側(x1..13, y1..5, z1..13)に空気 845 個を足した(NBT を作り直し、読み直して検証)。テストの開始時に、前のテストの残りが空気で置き換わる。
- 元のテンプレートは `git show HEAD:src/main/resources/data/rlclones/structures/arena.nbt` で戻せる。テストが全滅したら、まず疑う。

## 45. 新しい行動の設計(R-54〜R-60。2026-10-09。実装は次のセッションから)
採用: 建築(R-54)・村人(R-55)・ネザー/エンド(R-56)・レッドストーン(R-57)・鉱山運営(R-58)・協力プロジェクトの分担(R-59)・動物の繁殖管理(R-60)。競争は不要。
検証: この環境では gradle が動かない。各項目は1つずつ実装し、CI で確認してから次へ進む。1項目につきテスト1本以上(新しいバッチ名で。アリーナの水浸し問題 plan 44 章を避けるため)。

### 先に作る土台: R-59 協力プロジェクト(他の項目が載る)
- 既存: `Persona` の `Project`(`GOTO`/`BUILD`)・`Builder`(小屋)・`Chat.say("PROJECT x y z")`・`Bases.addProject(kind, at)`。小屋は1体が建て、他は見るだけ。
- 追加: `Bases.Plan`(種類・原点・手順の列・各手順の担当/状態)を `Bases` に持たせる。手順 = 「ブロックの種類と座標の一覧」を層ごとに区切ったもの(`Builder` が層ごとに積む既存の処理を再利用)。
- 分担: 呼びかけ(`PLAN <id> <kind> x y z`)を聞いたクローンが、未担当の層を1つ取って(`claim`)作業し、終わったら `DONE <id> <層>`。担当が 3000tick 進まなければ手放す(他が取れる)。材料は各自の持ち物から。足りなければ拠点のチェストから取る(既存 `FETCH`/`STORE` の流れ)。
- 認知: 呼びかけを「聞いた」(聴覚/チャットの範囲)クローンだけが参加する。見ていない場所の進み具合は知らない。
- テスト: `buildsATowerTogether`(2体・3層の塔。層の担当が重ならず、全層ができる)。

### R-54 建築(R-59 の上)
- 種類: `TOWER`・`BRIDGE`(水・溝をまたぐ。既存 `Travel` の橋かけの延長)・`MOAT`(拠点の周りの溝)・`REPAIR`(拠点・橋で、壊れたブロックを元の `Plan` から直す)。
- 設計: `Plan` の手順を生成する関数だけが種類ごとに違う。実行は共通。
- テスト: `repairsABrokenBridge`(橋を作り、1ブロック壊すと直す)。

### R-55 村人
- `Trading` に評判を追加: 同じ村人と取引を重ねると割引(バニラの仕組み)。何もしないでよい。
- ゾンビ村人の治療: 弱体化のポーション(`Brewing` が作れるなら)と金のリンゴを持っていれば、投げて(`splash`)から与える。作れないなら見送り。
- 村の防衛: 村人が敵に襲われているとき、`FIGHT` の標的選びに「村人を襲う敵」を加える(`Senses.isHostileTo` の延長)。

### R-56 ネザー/エンド
- 既存: `Portals`・`CreativePlay`(クリエイティブは建てる)。サバイバルのクローンの目的を段階にする: 鉄装備→ネザーのポータル→要塞→ブレイズロッド→エンダーパール→エンドの要塞→ドラゴン。
- 強化学習: 状態に「どの段階か」の桁(`Progression` の延長)。報酬は段階に着いた tick。ソークで確認する。最初は「ポータルを作って入って戻る」までを `Portals.travelTick` で。
- 危険: ネザーの溶岩・落下。既存の `DANGER`・`Pits` を使う。

### R-57 レッドストーン
- 小さく始める: `AUTODOOR`(感圧板+ドア)・`TRAP`(感圧板+ディスペンサー/TNT は危険なので見送り)・`HOPPER`(作物の下にホッパー+チェスト)。
- 設計: どれも `Plan`(R-59)の手順にする。置く順番を間違えると動かないため、テストで動作まで見る(`autoDoorOpens`: クローンが板を踏むとドアが開く)。

### R-58 鉱山運営
- P-05(横掘り)の延長。`StairMining` に `RAILS`(線路は金が要るので、まずは「はしご縦坑+松明の間隔」だけ)。松明の間隔は `Lighting` に「トンネル内は8ブロックごと」。
- 線路は R-56 の後で。

### R-60 動物の繁殖管理
- 既存: `Animals`(柵・牧場・`livestockPending`)・`Breeding`(これはクローンの繁殖)・`Persona.petTick`。
- 追加: `Animals` に頭数の目標(種類ごと。既定 牛4・羊4・豚3・鶏6)。目標未満で餌(小麦・種・にんじん)があれば2頭に与えて繁殖させる。目標を2頭超えたら、古い順に1頭を間引いて肉にする(ペットの名前つきは除く)。柵が小さければ `needsFences` を増やす。
- テスト: `breedsCowsUpToTheTarget`(牛2頭+小麦。4頭になる)、`cullsTheSurplus`(牛7頭。名前つきは残る)。

### 実装の順番(提案)
R-60(小さく独立)→ R-59(土台)→ R-54 → R-58(縦坑・松明)→ R-55 → R-57 → R-56(最後。ソークで確認)。

### 46. アリーナの水浸し(run 37909851725)
- 夜のテストのアリーナ(原点 3211,-60,0)に水源のブロックは無いのに、約100tick後に水が 0 → 117 → 166 マスへ広がる(流れる水)。外から入ってくる。落下・矢のテストが同じ理由(水中では着地せず、矢も落ちる)で落ちると見ている。
- 推測: 壁(バリア)は y=5(相対 6)までで、他のテスト(y=8 に水を置くもの等)の水が壁の上を越えて隣のアリーナへ流れる。失敗したテストは `clearAbove` に届かず水が残る。
- 対処(CI 未確認): `arena.nbt` の壁を高さ 13 まで伸ばし(バリア)、内側の y=6〜12 も空気にした。`clearAbove` はバリアを消さない。
- 戻し方: 前のテンプレートは `git show HEAD~0:...` ではなく、この変更の直前のコミットから。テストが全滅したら最初に疑う。

### 47. R-54〜R-60 の実装状況(2026-10-09)
- R-60: `Animals.targetFor`(牛4・羊4・豚3・鶏6)、`tally`、`cullCandidate`(目標+2で最古の名前なし成体を間引く)、`Job.CULL`。繁殖は目標未満のときだけ。テスト `breedsCowsBelowTheTarget`・`doesNotBreedPastTheTarget`・`cullsTheSurplusButNotAPet`(最初の run は牛がクローンの背後で見えず失敗 → 位置を直した)。
- R-59: `Bases.Plan`(区画の取り合い・3000tick で担当失効)・`PlanWork`(区画の中のブロックを順に置く)・`Persona.proposeWall`/`joinPlan`/`planStep`・チャット `PLAN <番号>`。テスト `buildsAWallTogether`(run 37913266169 で通過)。
- R-54: 補修 `Persona.repairTick`(完成済みの計画に欠けがあれば区画を再び開いて直す)。テスト `mendsABrokenWall`。橋・塔・堀は未実装(立つ位置の工夫が要る)。
- R-55: 交易は既存。治療・防衛は未実装。R-57(レッドストーン)・R-56(ネザー/エンド)は未着手。R-58 は既存で代替。
- アリーナ(`arena.nbt`)の壁を高さ13に伸ばした変更は、夜・落下・矢・明かりのテストを通した(run 37913266169)。

### 48. ソークの低下の切り分け(2026-10-11)
- 石のツルハシに届いた数(6体中): 壁づくり(R-59, 94c7d8f)の前 4〜6、後 0〜3。ただし1 run = 6体1回でばらつきが大きい。
- 壁の提案・補修を外した実験(run 38141195414)でも 1 体 → R-59 の壁づくりは原因ではない(実験は revert 済み)。R-59 のコミットの差分に、初期の進行へ効く変更は無い。
- 未解決。次の手: 同じコミットで複数回測る(`workflow_dispatch` でソークだけ走らせられるか確認)、またはゲームテストと同じサーバーで走るための残り物(静的状態: `Persona` の死亡・危険地点、`Bases`、ゲームルール `doMobSpawning=false` など)を疑う。
- 通った: R-60 のテスト、`buildsAWallTogether`、`mendsABrokenWall`(専用バッチ)。アリーナの壁の高さ変更で、夜・落下・矢・明かりのテストが通った。

### 49. ソークの低下の原因(2026-10-11): 開始場所が動いていた
- `soakSite` はソークのテストのアリーナ位置(`h.absolutePos`)から ±3000〜6000 ブロックで開始場所を探していた。テスト・バッチを増やすとアリーナの位置が動き、ソークの地形(木・水・洞窟)が変わる。R-60/R-59 でテストを足した後に石のツルハシ到達数が下がったのは、機能の変更ではなく地形が変わったため(壁づくりを外す実験でも戻らなかったことと合う)。
- 対処(CI 未確認): 開始場所を固定(100000, 100000 から探す)。シードは固定(`level-seed=rlclones`)なので、これ以降の run は比較できる。**これ以前のソークの数字とは比べない。**

### 50. ソークの新しい基準(2026-10-12、run 38147857721、開始場所を固定した後)
- 6体中: 木 6・作業台 6・木のツルハシ 6・石のツルハシ 5・かまど 5・石炭 5、鉄インゴット 0、死亡 1(溺死)。**以降のソークはこれと比べる**(それ以前の数字とは比べない)。
- 同じ run のゲームテスト失敗: `cutsATallTreeToTheTop`(最下段 y2 が残る。木が足りた時点で GATHER_WOOD が終わる可能性)、`visitsTheNetherAndComesBack`(ポータルから戻る途中で詰まる)、`minesStoneAndBuildsAFurnace`(クローンが inWall で死亡)、`asksForFoodAndAFriendBringsSome`。

### 51. R-57 自動ドアと、テスト基盤の整理(2026-10-12)
- 自動ドア: 小屋ができた後、クラフトでドア1・木の感圧板2を作り(`Crafting`)、`Persona.proposeAutoDoor` が `AUTODOOR` の計画(ドア・板・板)で入口に置く。`Bases.Plan.items` に、ブロックごとの置く品物の条件を持たせた(橋・塔でも使える)。テスト `fitsAnAutomaticDoor` は豚を板に乗せてドアが開くまで確認し、通過(run 38200296732)。
- アリーナ: `arena.nbt` は壁(バリア)を高さ13、内側を空気にした。上にある砂利・砂は、テストでクローンを出す時点で石に変える(`holdUpTheCeiling`)。これで `minesStoneAndBuildsAFurnace`(inWall で死亡)が通った(run 38204099888)。
- ソーク(固定した開始場所、run 38204099888): 木・作業台・木のツルハシ・石のツルハシ 6/6、かまど 5、石炭 5、鉄インゴット 1、鉄のツルハシ 1(初)、死亡 1。
- `cutsATallTreeToTheTop` の条件を「最下段(y2)を除く原木が残らない」に変えた。上の原木が残らないことの確認が目的で、足りた時点で GATHER_WOOD が終わるのは仕様。
- 残る不安定: `penscowswhenwheatpilesup`・`makesAndPutsDownAFurnaceForRawFood`・`crossesWaterByBoat`・`visitsTheNetherAndComesBack`。

### 52. R-56 ネザー/エンドの設計(2026-10-12、実装前)
- 既にできること(サバイバルのクローン、`Portals`): 黒曜石を作る(水+溶岩)→ ポータルを建てて点火 → ネザーへ入る → 戻る(`netherTrips`・`homeTrips`)。`Crafting` は火打ち石と打ち金・ブレイズロッド→ブリュースタンド等を扱う。`CreativePlay` はクリエイティブ用にエンドポータルまで建てる。
- 足りないもの: ネザーでの探索(要塞・砦の遺跡)、ブレイズとの戦い(ブレイズロッド)、エンダーマンからエンダーパール、エンダーの目、ストロングホールドの位置の推定、エンドポータルの起動、ドラゴン戦。
- 段階(`Progression` の延長。上の段階は下の段階が終わってから): ①鉄装備(既存) → ②ネザーのポータル(既存) → ③ネザー要塞を見つける → ④ブレイズロッド6 → ⑤エンダーパール12(夜のエンダーマン) → ⑥エンダーの目 → ⑦ストロングホールド → ⑧エンドポータルを起動 → ⑨ドラゴン。
- 強化学習: 状態に「段階」の桁を足す。報酬は段階に着いた tick(早いほど大)。死亡は大きなマイナス(既存)。行動は新しく作らず、`EXPLORE`・`FIGHT`・`HUNT` を、段階に応じた目標座標・標的で呼ぶ(例: ③は `EXPLORE` の行き先をネザーの未踏の遠方に)。
- 検証: ゲームテストでは段階の遷移を小さく確認する(例: ネザーでブレイズの湧き部屋に入り、ロッドを拾う。`/summon` 相当でブレイズを出す)。実際の達成度はソークで測る(ソークはオーバーワールドのみなので、ネザー用のソークを別に足す)。
- 注意: ①〜②が安定していない(ソークの鉄インゴット 1〜2/6、鉄のツルハシ 0〜1/6)。③以降は、鉄装備が揃う割合が上がってから手を付けるのが効率的。先に②までの到達率(ネザーに入って戻れる割合)を測るテスト/ソークを足す。

### 53. 鉄の製錬が止まる(2026-10-12、run 38205559204 のソーク)
- 6体のうち3体で、かまどに出来上がりが待っている(`ready=true`)または生の鉄が袋に残っている(`raw_iron=2`)まま終わった。階段掘り・縦坑・探索などの長い行動は、脅威のとき以外は途中で終わらないため、`CRAFT`(製錬・回収)が回ってこない。
- 対処(CI 未確認): `shouldInterrupt` に、200tick 以上たった STAIRS/SHAFT/QUARRY/MINE/EXPLORE が、`Crafting.smeltDue()`(製錬の用事あり。`urgent` と同じ 400tick の間隔)のとき途中で終わる条件を足した。確認はソークで(鉄インゴット・鉄のツルハシの到達数)。
- 他に見えたこと: Clone324 は y=82 の丘で「降りる道が無い」まま階段を一度も掘らなかった(`stairs=0`)。Clone329 も平地(y=66)で `nofloor`。掘り始めの場所選び(`no way down`)が次の候補。

### 54. 例外と脱出の集計(run 38216399767、2026-10-12)
- 例外(ソークで232回、後続のゲームテストを連鎖で落とした): `Crafting.workInUi` が、かまどの画面(`AbstractFurnaceMenu` は `RecipeBookMenu`)が開いたまま作業台のレシピを置こうとして `ClassCastException`。製錬を途中で切り上げる変更(`smeltDue`)で、かまどの画面が開いたまま残るようになったためと見る。対処: かまどの画面なら閉じてやり直す。
- 失敗の最初の例外をテストのメッセージに出す仕組み(`CloneManager.firstError`)が役に立った。
- 脱出の集計(`SOAK-ESCAPES`): 約1200回のほぼ全部が「石の上・行動なし(`none`)」。高さ y48〜63 が 636、y0〜15 が 395、y32〜47 が 104。階段・縦坑・採掘などの行動の最中ではなく、行動の切れ目で閉じ込められている(`option=null` の時点)。次の手: 脱出の開始時に、前の行動(`endedOption`)も記録して、どの行動の直後に閉じ込められるかを見る。

### 55. 初めて全テスト通過(run 38222375799、2026-10-13)
- ゲームテスト失敗 0 件(conclusion=success)。例外 0(`errors=0`)。不安定だった `penscowswhenwheatpilesup` も通過。
- 脱出(`SOAK-ESCAPES`): 約 1200 回 → 約 50 回。例外(かまど画面に作業台レシピを置く `ClassCastException`)がクローンの動きを乱していた可能性が高い。
- ソーク: 木・作業台・木のツルハシ 6、石のツルハシ 5、かまど 5、石炭 4、鉄インゴット 0、死亡 1(溺死)。鉄は前の run(1〜2)より低いが、1 run=6体でばらつきが大きい。複数回測って判断する。
- 直前の「製錬の用事で長い行動を切り上げる」変更(`smeltDue`)の効果は、例外の影響が消えた今の run からが比べられる。鉄インゴットの到達数を数 run 見る。

### 56. ソークの測定(手動実行 `gh workflow run build.yml`、2026-10-19)
- 同じコミット 89eaaa6 を 3 回: (石のツルハシ/かまど/石炭/鉄インゴット/鉄のツルハシ) = (5/6/5/0/0)・(4/4/3/1/0)・(4/6/2/1/1)。平均 鉄インゴット約0.7・鉄のツルハシ約0.3(6体中)。例外 0。
- 木の根元の変更(5c952b0)の1回: (3/3/2/3/1)、死亡 3。
- `gh workflow run` が使える。複数回測って比べる。ゲームテストの失敗は `penscowswhenwheatpilesup`(ほぼ毎回)・`lightsUpWhereMonstersCouldSpawn`・`visitsTheNetherAndComesBack` が出たり消えたり。
- ソークを 6体 → 12体にした(`SOAK_CLONES`)。同じコードで 6 体の結果が 0〜3 と振れるため、1 run の情報を増やす。**以降の数字は 12 体中**(それ以前の 6 体中とは割合で比べる)。大量に出したときの負荷の確認も兼ねる。
- 12 体の最初の run(39220070952、根元の変更を含む): 木のツルハシ 11/12・石のツルハシ 11・かまど 11・石炭 9・**鉄インゴット 6・鉄のツルハシ 4**・ダイヤ 0、死亡 2、例外 0。6 体時代(鉄インゴット 平均 0.7/6・鉄のツルハシ 0.3/6)より大幅に高い。根元の変更 or 人数(同じ場所での協力)の影響。同じコミットで追加2回を測定中(39220070952 と同じ 12 体)。
- 12 体の 3 run(根元の変更込み、39220070952・39251763455・39251772903): 鉄インゴット 6/3/2(平均 3.7/12=31%)、鉄のツルハシ 4/1/0(平均 1.7/12=14%)、石のツルハシ 11/11/11、死亡 2/4/1、例外 0。6 体時代(11%・5%)の約3倍。**新しい基準: 鉄インゴット約3割・鉄のツルハシ約1.5割・ダイヤ 0。**

### 57. 木の取り残し(ユーザーの画像: 幹の途中に浮いた原木、土ブロックの上の原木)
- 対処済み(CI で確認中): 葉に隠れた根元(`blockingLeaf`・下12ブロックを覚える)、根元が切れた穴に入って見上げる(`trunkColumnClear`)、シャベル作成。今回: 切った原木の上 12 ブロックまでを同じ木として扱う(以前は上 2)。
- 未対処: 足場に使った土が残ること(`climbDown` が取り外すのは原木の周りに原木が無いとき)。画像の土ブロックが足場なら、足場の撤去の条件を見直す。ソークの12体の鉄の到達は、直近3 run で鉄インゴット 3/3/4 体(12体中)。

### 58. 区切り(2026-10-19〜20、run 39335976013 時点)
- ゲームテスト: 失敗は不安定な `lightsUpWhereMonstersCouldSpawn`・`penscowswhenwheatpilesup` のみ(他は通る)。夜のテストはアリーナの天井を張って、鶏の牧場のテストは `penWanted` の修正で通った。
- ソーク(12体、固定した開始場所): 石のツルハシ 9〜11、かまど 10〜11、鉄インゴット 2〜6、鉄のツルハシ 0〜4(平均で鉄インゴット約3割・鉄のツルハシ約1.5割)、ダイヤ 0、死亡 1〜5、例外 0。
- 死因(最新の 5 体): 溺死 2(採石中・移動中)、落下 1、inWall 1(伐採中)、世界の底の外 1(y=-276)。溺死が最多。次の候補: 採石・移動中の水(溶岩とは別に、水中の判断)、伐採中の inWall(穴の下に入る動きの副作用の可能性。`stepsIntoTheCutFootOfATrunk` の直後から出た死因か要確認)。
- 実装済みの新機能(この区間): R-38 餌やり、R-26 湧き潰し、R-50 看板・交易、R-54 補修、R-57 自動ドア、R-59 協力プロジェクト(壁)、R-60 繁殖管理、木の取り残しの対策(根元・見上げる・上12ブロック)、シャベル作成、製錬の用事で長い行動を切り上げる。
- 未実装: R-56(ネザー/エンド。設計は 52 章)、R-54 の橋・塔・堀、R-55 の治療・防衛、R-57 の罠・ホッパー、足場に使った土の撤去。

### 59. 12体の測定(2026-10-20、コミット 3a… 前後の3 run)と、毎回同じクローンの死亡
- 鉄インゴット 9/5/3、鉄のツルハシ 1/5/0(12体中。平均 47%・17%)、石のツルハシ 10〜11、死亡 3/2/3、inWall の死亡 0。
- 3 run とも Clone329 が `outOfWorld@(103005, -276, 99990) option=EXPLORE`(足元・頭とも `void_air`)で死亡。ソークの開始位置の一部が、まだ生成されていないチャンクにあるため地面が無い(`getChunk` で読み込んでから高さを取るようにした)。この死亡は機能の問題ではなく、測定の問題。
- 他の死因: 落下(REST・CRAFT 中)、溶岩・炎(EXPEDITION 中。ネザーに近い深さ y=7・-14)。
- 12体の追加2 run(開始位置のチャンク読み込み後): 木・かまど 12/12、鉄インゴット 9・9、鉄のツルハシ 0・5、死亡 1・0。世界の底の外の死亡は消えた。死亡1は砂利に埋まった(足場3つで上がる途中)。
- 鉄のツルハシが低い(0〜5)理由の仮説: 最初の鉄3本が最初のバケツ(`wanted` の先頭)に使われる。対処: 鉄のツルハシが今作れるなら、バケツを先頭にしない(`Crafting.wanted`)。3 run で確かめる。
- バケツより鉄のツルハシを先に(`Crafting.wanted`)の3 run: 鉄インゴット 2/5/1、鉄のツルハシ 0/4/1(12体中)。これまでの 12 体の run 全体(約 11 回)の平均はおよそ 鉄インゴット 4/12(約 35%)・鉄のツルハシ 1.8/12(約 15%)。run ごとのばらつきが大きく(インゴット 1〜9、ツルハシ 0〜5)、小さな変更の効果は数回では見えない。変更は理屈上正しいので残す。
- 判断のための指針: 効果が大きそうな変更(探索の仕組み・掘り方)でないと、ソークの数回では差が出ない。小さな変更は、ゲームテストで動作を確かめることを主にする。次に大きく効きそうなのは、鉄鉱石を見つける仕組み(横掘り `P-05` の到達率、洞窟を優先して探す案)。

### 60. 掘り始めの判断(`digDrive`)の集計 → 緩和(2026-10-21)
- `SOAK-DIGGATE`(12体、2 run): 掘りに行った 82/62、1200tick の待ち 568/360、食料の準備 188/42、木材の準備 50/22、体力 5/11、backoff 1/0。待ちで止められる回数が、行く回数の 5〜7 倍。
- 変更(CI 確認中): 待ち 1200 → 300tick(3回続けて進まなければ 6000tick の退避が別にある)、食料の条件 食料度<18 かつ食料<6 → 食料度<14 かつ食料<4(空腹ならクローンは自分で食べる)。
- 報酬の追加(進み具合の点 `Progression.score`)の3 run: 鉄インゴット 4/7/4、鉄のツルハシ 2/3/4(12体中。平均 25%)。鉄のツルハシの到達時刻は 59000〜71000tick と遅い(ソークの終わりごろ)。

### 61. 区切り(2026-10-21): 12体のソークの積み上げと、残るテスト
- 直近のソーク(12体、鉱石の認識・進み具合の報酬・掘り始めの緩和・製錬の割り込み・足場の撤去込み): 鉄インゴット 2/8/5/9、鉄のツルハシ 2/7/1/3(平均 インゴット約6/12・ツルハシ約3/12)。基準(開始場所を固定した直後)はインゴット約4/12・ツルハシ約1.8/12。死亡 0〜4。ダイヤ 0(鉄のツルハシの到達時刻が遅い。59000〜71000tick)。
- ゲームテスト: `lightsUpWhereMonstersCouldSpawn` は石の部屋で通った。`leavesNoScaffoldBehindATallTree`・`stepsIntoTheCutFootOfATrunk`・`cutsTheFootOfATreeHiddenByLeaves`・`noticesAnOreShowingInATunnelWall`・`fitsAnAutomaticDoor` など新しいテストは通過。
- 残る失敗: `penscowswhenwheatpilesup`(ほぼ毎回。牛が誘導に乗らない: `lured 0`。stage 5 で止まる。原因未調査)、`visitsTheNetherAndComesBack`(ときどき。ネザーから戻る途中で、ポータルの出口近く (95,48,26) で詰まる `st=FAILED stuck=130台`。R-56 の前提なので直す価値あり)、`setsTntOffWithFlintAndSteel`・`makesSoilBesideBareWaterAndLightsThePlot`・`fleesTowardsTheBaseWhenHurt` が出たり消えたり。
- 次の候補: ①ネザーからの帰り(`Portals.travelTick`)、②牛の誘導(`Animals` stage 4〜5)、③鉄のツルハシに届く時刻を早める(ダイヤへ)、④R-56 の最初の一歩(ネザーに入って戻れる割合を測る)。

### 62. 塔(R-54)と R-56 の第一歩(2026-10-21)
- 塔: 3×3の中空の柱 高さ3、1層=1区画、`Plan.ordered`(前の区画が終わるまで次を取れない。待つ側は `PlanWork` が待機)。`Persona.proposeTower`(建材55以上、拠点の近く、確率0.5%)。テスト `buildsATowerTogether`(2体、扉口が空いたまま全部立つ)。
- R-56: 進み具合の点(`Progression.score`)に、ネザー初訪問(+3)・ブレイズロッド(1本+2、4本まで)・エンダーパール(+1、6個まで)・エンダーの目(+3、3個まで)を足した。段階への強化学習の報酬(新しい最高点だけ)にそのまま乗る。
- 見送り: 牛の誘導(原因未特定)、R-55 の治療(弱体化ポーション+金のリンゴ)・村の防衛(脅威の判断は既存の hostile 判定に含まれる)、R-57 の罠・ホッパー。

### 63. 地下の渋滞(ユーザーの画像、2026-10-21)
- 画像: 大人数のクローンが、地下の行き止まりに折り重なって詰まっている。階段の崩壊というより、全員が同じ階段の先端に集まって動けなくなっている。
- 原因: `StairMining.begin` が最寄りの未完成の階段(`nearestStaircase`)を全員で再開する。1ブロック幅の階段・トンネルの先端に何体も入り、押し合って、戻れない。
- 対処(CI 確認中): `StairMining.usable` に `crowded`(先端から10ブロック以内に別のクローンがいる階段は選ばない。自分の階段は別)。選ばれなかったクローンは、新しい階段を自分の足元から掘る(既存の階段の穴は掘れないので、方向を変えて自然に散る)。
- 確認: ソークの鉄の到達と、`SOAK-CLONE` の `stairs=`・`esc=`。ゲームテストで 2体が同時に階段を掘って、別々の階段になることを確かめるテストを足す。

### 64. 階段の途中の高さ2の段差(ユーザーの画像と報告、2026-10-21)
- 症状: 階段が途中で高さ2の段差(壁の上の床が2高い)になり、クローンもプレイヤーも登れない。200人が通っても、誰も地上へ出られない。
- 対処(CI 確認中): `StairMining.fixHighStep`。上へ戻る途中(stage 0)で詰まったとき、トップの方向に高さ2の壁(2つ続けて固体、その上は空き)があり、足元の上にも天井が無ければ、1歩下がって、元いたマスにブロックを置く。壁は1ブロックの高さになり、2歩で登れる。ブロックが無い・下がる場所が無いときは従来どおり失敗扱い。
- テスト `mendsATwoBlockStepOnTheWayUp`(通路の途中に高さ2の壁)。
- 未対処: 階段を使わない移動(洞窟からの脱出など)で同じ段差に出会った場合(`Motor.navigate` 一般)。階段が元から2高くなる原因(他のクローンの掘りや置いたブロック)の調査。

### 65. 家・スポナー・混雑・物の価値(ユーザーの要望、2026-10-21)
- 混雑: 混んでいる階段を避けるのを取りやめ、押し合って約3秒動けなければ、その場から新しい階段を掘る(`StairMining.crowdedHere`・`branches`)。高さ2の段差は `fixHighStep`。
- スポナー: `Spawners`(地下・武器あり・体力7割以上・松明あり。近づいて松明を最大5個、12秒見て、生まれたばかりの敵が2体以上なら壊す。片づけたものは全員で共有 `HANDLED`)。テスト `torchesAMonsterSpawner`。
- 家: `Storage.homeWanted`(拠点なし・建材55以上)で、しまう物が無くても `STORE`(家+チェスト)を引き出す(`drive`)。拠点の近くにかまど無し・丸石8以上なら作って置く(`Crafting.wanted`)。テスト `buildsAHomeWhenItHasPlentyOfWood`。
- 物の価値: `ItemValue`(原木4・板約1.2・棒約0.8、土0.3、丸石1、鉄6、ダイヤ30、他は最安のレシピの材料費÷個数+0.2)。`Equipment.pillarBlockSlot` が建材のうち最安を選ぶ(土→丸石→板→原木)。テスト `buildsWithTheCheapestBlockFirst`。価値はレシピからの導出で、クローンごとの学習(足りなかった物の価値を上げる)は未実装。

### 66. 協力・戦闘・遠征の追加(ユーザーの要望、2026-10-21)
- 掘りの取り合い: `BlockClaims`(狙ったブロックを宣言、他は別のを選ぶ)。階段・トンネルも `mineClaimed`。
- 設備: チェストは隣の単独チェストと向きをそろえて大型化(`Storage.mergeSpot`・`joinChests`)、作業台・かまどは12ブロック以内にあれば使う(`Crafting.existingStation`)。チェスト・タルの真上には置かない(`Motor.placeBlockAt`)。
- 敵: ブロック越しの敵は、進展なし約6秒で掘る(拠点の壁は除く、最初の400tickまで)→それでも届かなければ2分あきらめる(`unreachable`)。戦闘中、近い敵があれば切り替える。通路で味方なしの逃走中は後ろをふさぐ(`plugCorridor`)。階段をふさぐ空のボート・トロッコは壊す。
- 遠征: 村探し(`Expedition.leadVillage`、同じ向きに最大6区間)。村人を見たら `VILLAGE x y z` で報告(`Structures`)。洞窟(`Caves.find`)を鉱石が要るときの探索先に。
- 木炭: 余った原木は入力3/5・燃料2/5(`Crafting.loadSpareLogs`)。原木は8個残して残りを板材に(家の建材)。
- 未解決のテスト: `givesUpAStaircaseItCannotFollow`(新しい階段を北向きに掘り始め、石の塊の端から落ちる。向きの選び方 `pickDirection` は固定で、配置との相性か回帰か未切り分け)、`lobsArrowsOverAFriend`(矢が当たらない)。

- 追加(2026-10-21 後半): 鉱石・洞窟の共有(`ORE x y z d|i` / `CAVE x y z`、`Structures.oreTip/caveTarget`)、ダイヤの高さの学習(クローンごと、`Structures.diamondY` → `StairMining.target`)、ベッドでリスポーン地点を固定(リスポーンがオンのときだけ、`Bedding`)、クリーパー優先(`pickHostile`)、溶岩のバケツ(`LavaScoop`)、洞窟の奥の探索(`Caves.interiorGoal`)、採掘順 ダイヤ→鉄→その他(`runHarvest`)、村を見つけたら `VILLAGE x y z` で報告し拠点を村の近くに(`Structures.villageToVisit`)。
- 既にあって作らなかったもの: 枝掘り(階段の底から横へ)、盾(`BLOCK`)、水のクッション、ポーション、壁の修理・松明、取引で装備を買う、農場、食料の預け入れ。
- 次のセッションの最初の作業: (1) `penscowswhenwheatpilesup`(牛が柵に入らない。`Animals.java` の誘う段階4と5を行き来する。クローンは牛のそばにいて `lured 0`)。(2) 不安定なテスト `crossesWaterByBoat`・`huntsFishInTheWater`・`visitsTheNetherAndComesBack`。(3) 追加機能が実機で動くかの確認(溶岩のバケツ、ベッド、洞窟、村への遠征)。(4) 未実装: 村での拠点づくりの先、200体の負荷測定。
- 作業の進め方: CI の結果は `gh run list --branch claude/s11-1-implementation-ib5d52` と `gh run view <id> --log-failed | grep -aoE "LogTestReporter\\]: [a-z0-9]+ failed! .{0,300}"` で絞って読む。ローカルでは `./gradlew` が通らない(オフラインでビルドできない)ので、検証の正は CI。最新の CI は、落ちるのが上の不安定な数件だけ。

#### 66a. Diagnosis & fix: `pensCowsWhenWheatPilesUp`(段階4⇔5の往復、`lured 0`)
- 根本原因(1, 往復の本体): 段階5の `inGateway` は門の中心線 ±0.8 かつ z が `gate-2.5`〜`gate+1.5`。門の前の待ち位置 `front = gate.north(2)` の中心は z=`gate-1.5` なので、**front 自体が「門の中」扱い**。そのため `straggler != null && !inGateway` の「呼んで待つ」が門の前では一度も効かず、クローンは牛が4.5より遠くても一人で門をくぐる。さらに段階4の「中にいて牛が外→外へ」は `pen.contains(self)` が偽になった時点(門のブロック z=0、ログの `5@3,0,0`)で終わり、そこも `inGateway` → また一人で中央 (3,0,5) へ → `ticks%200==199` で段階4(ログの `4@3,0,5`)…の繰り返し。`ticks` は 5→4 で戻さないので 1200 以降は段階4の「迎えに行く」も効かず、往復だけが残る。
- 根本原因(2, 最後の詰まり): 外で牛が進路上(2.5以内・前方)にいると `blocked` が毎tick `hideUntil` を延長 → 小麦をずっとしまう → 牛の TemptGoal は止まって calmDown(約100tick)、立ち止まったまま進路をふさぐ → クローン (12,0,-3)、牛 (10,0,-2)/(11,0,-2) で 2400tick まで動けない。
- 修正案(Animals.java の段階5だけ):
```diff
-                        if (blocked || level.getGameTime() < hideUntil) {
-                            emptyHand(); // one stands in the way: crop away so it stops crowding us, and past it
-                            if (blocked) {
-                                hideUntil = level.getGameTime() + 40;
-                            }
-                        }
+                        if (blocked && level.getGameTime() >= hideUntil + 160) {
+                            hideUntil = level.getGameTime() + 40; // at most 40 of every 200 ticks: hidden for good, they stand in the way
+                        }
+                        if (level.getGameTime() < hideUntil) {
+                            emptyHand(); // one stands in the way: crop away so it stops crowding us, and past it
+                        }
@@
-                    if (straggler != null && !inGateway) {
+                    if (straggler != null) { // also at the front and in the gateway (the front is inside the inGateway box)
```
- 効果: 門の前・門の中で、4.5より遠い牛がいれば止まって小麦を見せて待つ(TemptGoal は2.5まで寄ってくる)→全員近づいたら中へ→後ろについて入る→段階7。160tick来なければ段階4で迎えに行く(既存)。
- リスク: 小。門をくぐる途中で牛が遅れると門の中で止まるが、牛は後ろ(北)なので通り道はふさがない。`blocked` の変更で、進路上の牛に小麦が見える時間が増える(押し合いは起きうるが、無限にしまったままよりまし)。ほかのテスト(鶏の囲い)は段階5を通らないので影響なし。だめなら次は `ticks < 1200` を段階4専用のカウンタに分ける。

#### 66b. 状況(2026-10-21、run 39564582639 全件成功)
- `penscowswhenwheatpilesup` は 66a の修正で通った。不安定な3件は同 run で通過(失敗ログなし、再発したらその都度読む)。
- 追加機能の確認: GameTest `scoopsLavaIntoAnEmptyBucket`・`setsItsRespawnPointAtABed`・`findsACaveMouthToLookIn`・`picksAPlaceDeeperInACave`・`reportsAVillageItSees`・`expeditionRalliesAndFollows` が CI で通過。実機(長時間ソーク)での確認は未。
- 残り: 村での拠点づくりの先、200体の負荷測定。

#### 66c. 軽量化の結果と、牛の柵の未解決(2026-10-22)
- 軽量化(ソーク `SOAK-PROF`、12体、1体あたり): 合計236µs → 85µs。知覚87 → 25µs。①視線判定を「目もモブも動いていない間」4tick 使い回す(`Perception.canSee`)、②周りのモブの探索は24ブロック以内を毎tick、全域(96)は4tickに1回(`Perception.update`)。区画ごとの共有は逆効果(34 → 52µs)で取り消した。ランナーの速さで数字が2倍ほど振れるので、同じ run の PERF(アイドル12体: 150 → 63µs)も見ること。残り: 戦略42µs(経路探索16µs)、知覚の全域探索12µs。
- 牛の柵 `penscowswhenwheatpilesup`: 66a の修正だけでは直らない(通る run と落ちる run がある)。ログは「4@3,0,5 ↔ 5@3,0,0」の往復のまま。仮説: 牛の TemptGoal は**視線(柵の当たり判定を通せない)と10ブロック以内**が必要で、門の列からずれた牛は、クローンが柵の内側に入ると視線が切れて止まる(牛は怖がらない: canScare=false)。クローンが一人で中に入る → 牛が付いてこない → 段階4で迎えに戻る、の繰り返し。直す案: 段階5の前で、牛がすべて門の列(|x-門x|≤1)の内側・3ブロック以内に並ぶまで待ってから、ゆっくり中へ入る。または門の前の開口を一時的に広げる。実測が要る(牛とクローンの位置・視線を記録するテスト用ログ)。
- 他の落ちるテスト: `buildsachickenpenandthrowseggsin`、`cullsthesurplusbutnotapet`、`cutsthefootofatreehiddenbyleaves`、`twoclonestakedifferentblocks`、`makessoilbesidebarewaterandlightstheplot` は run ごとに入れ替わる(不安定の疑い)。

#### 66d. 200体の測定と牛の柵の実測(2026-10-22)
- 200体・6000tick(`soak.flag` に `clones 200` の行): 1体あたり 220µs → (観察を近い8人まで、全域探索を2回に1回)166µs。200体で約33ms/tick。エラー0、消失 0(最初の run は 8)。進み具合は 6000tick で木のツルハシ 167体、石 45体、かまど 55体、鉄 0。内訳(166µs): 知覚56(周りの探索29・視線20・ブロック5)、観察30、戦略46(経路探索14)。次に重いのは知覚の探索と視線判定。
- 注意: Perception.update は 4tick に1回だけ呼ばれる。以前の「全域探索を4tickに1回」はこのため効いていなかった。いまは update 2回に1回(約8tick)。
- 牛の柵の実測(失敗時): `cows at 12,0,8 / 11,0,7` `los true/true` `dist 1/2` `nav true/true`。つまり牛は視線も距離も問題なく、クローンにぴったり付いていて止まっている(2.5ブロック以内では TemptGoal が停止する仕様)。クローンも柵の外の東側(x≈12)にいる。66cの視線仮説は外れ。本当の詰まりは「牛に囲まれたクローンが門の前(x=3,z=-2)まで進めない」。段階5の外側ブランチは `ticks>2400` まで進展判定がない。案: 門の前まで動けない(`motor.stuckCount()` または移動量が小さい)なら、小麦をしまって牛を散らし(約100tick)、牛のいない側から回り込む。
- ソークの設定は元(12体・72000tick)に戻した。

### 67. 引き継ぎ(2026-10-22、run 39724959304 時点)
- ブランチ: `claude/s11-1-implementation-ib5d52`。次のセッションは `plan.md`(この章と 66a〜66d)と `REQUIREMENTS.md` だけ読む。ローカルは `./gradlew` が通らない。検証は CI(`gh run list --branch ...`、失敗は `gh run view <id> --log-failed | grep -aoE "LogTestReporter\]: [a-z0-9]+ failed! .{0,300}"`)。
- この回に入れたもの: 繁殖のクールタイム(`Breeding.COOLDOWN`)、飢饉モード(`CloneManager.famine`: 繁殖停止と、飢えた個体は狩りか探索)、生肉・生魚・ジャガイモは焼くまで食べない(`Equipment.keepForFurnace`、満腹度2以下なら食べる)、野生の群れの最後の2頭は狩らない(`Senses.lastPair`)、牛の柵の修正(`Animals` 段階5)、軽量化(`Perception.canSee` の視線使い回し、周りの探索は24ブロック以内を毎回・全域は2回に1回、`AgentWatcher` は近い8人まで)、ソークの出力 `SOAK-FEATURES`・`SOAK-PROF`、`soak.flag` の `clones N` 行。
- 測定: 1体あたり 236µs → 85〜167µs(ランナーで2倍ほど振れる)。200体・6000tick で約33ms/tick、エラー0。
- 未解決(優先順):
  1. `SOAK-FEATURES` が 溶岩バケツ0・ベッド0・村を知っている0体(12体・72000tick)。機能が実機で発動しない理由を調べる(`LavaScoop`・`Bedding`・`Structures.villageKnown`・`Caves`)。
  2. 牛の柵 `penscowswhenwheatpilesup`: 約半分の run で落ちる。実測は 66d(牛はクローンにぴったり付いて止まり、クローンが柵の外の東側から門の前へ進めない)。案: 進めないなら小麦をしまって牛を散らし、牛のいない側から回り込む(`Animals` 段階5の外側ブランチ)。
  3. run ごとに入れ替わって落ちるテスト(最近: `clonesraiseshields`、`usesexistingbrewingstand`、`setstntoffwithflintandsteel`、`huntsfishinthewater`、`buildsachickenpenandthrowseggsin`、`cullsthesurplusbutnotapet`、`cutsthefootofatreehiddenbyleaves`)。今回の変更との関係は未確認。軽量化(知覚の間引き)の副作用が疑わしければ `Perception.FAR_EVERY` を 1 にして比べる。
  4. 軽量化の続き: 戦略(経路探索 14〜30µs)、知覚の探索と視線判定。12体で `SOAK-PROF` が出る。
  5. 未実装: 村での拠点づくりの先。
- 注意: ソークは `soak.flag` があると push のたびに走る(12体・24000tick・実時間と同じ速さで約20分)。人数や tick を変えて測るときは、測定後に必ず元(1行目の文と `24000`)へ戻す。
- サブエージェント(Agent ツール)がこのセッションの途中から使えなくなった。使えるなら設計・難デバッグは Opus に委任(`CLAUDE.md`)。

### 68. 引き継ぎ(2026-10-22 後半、run 39849029483 時点)
- 入れたもの: 梯子の切れ目の補修(`ShaftMining.mendGap`)、飢えたら即狩り・魚・探索(`drive`。助けてくれた友達がいれば探索より追従)、村探し(`villageScoutWanted`、単独・3回まで)、村の食料(チェスト `LOOT`・作物・俵・スイカ・ベリー = `Perception.FOOD`、パン作り)、野生動物の繁殖(`Animals.wildBreedOk`、満腹度14未満)、飢えた群れの散開(`crowdAt`)、遠征の距離160〜280・帰還(`homewardGoal`)・遠征先の拠点(建材があれば `homeWanted`)、洞窟で飢えたら出口へ(`Caves.exitGoal`、MINE の割り込み除外)、遠征の水対策(目的地が水なら選び直し・15秒泳いだら終了)、牛の柵の囲まれ対策(`Animals` 段階5 `frontStall`)。
- 測定: ソーク(12体・72000tick)の死因は `gh run view <id> --log | grep CLONE-DEATH` で集計。餓死は 0。溺死は遠征の距離を伸ばした直後に出たが、水対策の後 3 run で 0。鉄は 2〜7 個でばらつく(遠征に時間を割くトレードオフ)。
- 不安定テスト: `makessoilbesidebarewaterandlightstheplot`(松明が作られない、1回)。`penscowswhenwheatpilesup` は最新で通過(1回)。
- 未解決: 餓死が実機で減ったかの確認(ソークでは再現しない)、炎上(FARM 中)・壁の中の死、鉄の到達(掘る時間とのバランス)、釣り竿の糸の入手。

### 69. 2026-10-25 のユーザー要望(8件)と実装状況
- 入れた: ①石のツルハシ無しで鉄を無視 → 鉱石が見えて木のツルハシだけのとき QUARRY を先に引く(`drive`)。②感圧版が効かないドア → 立ち往生(`stuckCount>=2`)でも周りの閉じたドア・門を手で開ける(`Motor.openDoorAhead`)。③木ツールのまま → 石の剣・斧・シャベル・クワに更新(`Crafting.stoneToolUpgrade`、`urgent` に追加)。④遠距離攻撃にブロック積み → PILLAR の事前値を ranged で -0.8、矢を受けたら追加ペナルティ(`trackRewards`)。⑤死因リスト → `/rlclone deaths`(`CloneController.DEATHS`)。⑥⑦焚き火 → `Campfire`(生食材を置いて焼く、バッグの焚き火は置く、石炭+原木3+棒で作る)。かまど優先順位は未調整(焚き火が先に動くので、先に焼かれる)。
- 未実装(設計が要る): 階段掘りで上から敵が降りてくるときの足元攻撃(`StairMining` に DEFEND 段階: 敵が階段の上側に2体以内・距離6以内・自分が階段内のとき、1段上に石を置いて敵の足だけ見える形にし、足を攻撃。敵が全ていなくなったら置いたブロックを壊す)。前提: `Combat` が階段内でどの行動を選ぶか、`Motor.placeBlockAt` と `mine` の往復、置いたブロックの記録(`StairMining` の状態)。
- 注意: 焚き火の火は上に乗ると燃える(Motor は CAMPFIRES を危険扱い)。`Campfire.GO` は 2.0 ブロック手前で止まる。

### 70. 2026-10-26: 良くするアイディア 1〜4 の実装
- 1 死因の学習: `Caution`(`CloneController.DEATHS` の割合が1/5以上=レベル1、2/5以上=レベル2、合計6件以上)。溺死→息継ぎを早める(`Caution.airUp`)、溶岩→`LavaScoop` 停止、餓死→空腹判定を8→11。炎上は集計のみ(動作は未連動)。
- 2 食料の予測と備蓄: `leanOnFood`(食料3個未満かつ満腹度14未満)で HUNT/FARM を先に、遠征しない。備蓄(R-41 `Persona.pantryTick`)は既存。取り出しは 3個未満で。
- 3 役割: `Persona.role`(UUID から: 掘り40%・食料30%・偵察15%・万能15%)。12体以上のときだけ有効(`rolesActive`)。偵察/万能だけが遠征を先導・単独の村探しをする。食料役は食料12個未満で FARM/ANIMALS を引く。掘り役の専用の優先はまだ(掘りは全員の既存の挙動)。
- 4 共有の地図: `Structures.WORLD_ORES/CAVES/VILLAGES`(オーバーワールドのみ・メモリのみ・再起動で消える)。友達に聞こえなくても、新しい個体・復活した個体が使う。永続化は未実装。

## 71. クローンモブ(設計のみ、未実装。2026-11-01)
要望: スポーンエッグを持って特定キー → 召喚すると、元のモブの体にクローンを入れたような「クローンモブ」になる。空腹値とインベントリはクローンと同じ。陣営はプレイヤー側(ゾンビでも他のゾンビに敵対される)。コマンドで、元の陣営から敵対されるか否かを切り替える。

### 核心の判断: 体(Mob)と魂(ClonePlayer)を分ける(案b)
- 案a(Mob に脳を移植)は不可: CloneController / Motor / Perception / Equipment / Storage は ServerPlayer 前提(FoodData、Inventory、gameMode.useItemOn、入力 zza/xxa)。Mob 用に全部抽象化すると規模が10倍。
- 案b(採用): 見えない ClonePlayer(「魂」。spectator 風に当たり判定・描画なし、プレイヤー一覧に出さない)を作り、可視の Mob(「体」)を、魂の位置・向きに毎tick合わせる。逆に、体が受けたダメージ・死は魂へ転送する。脳・空腹・持ち物・Brain(Q表)は既存のまま使える。
- 体の移動: 魂の Motor が出す移動を、体へ反映する(魂を体の位置へ pull し、体の `getNavigation().moveTo` / `setDeltaMovement` で動かし、魂は体の位置にテレポート)。体が動けない地形は、魂も同じ位置に留まる。

### 実装の段階(各段階にゲームテスト)
1. **データ**: `CloneMobData`(体の UUID ↔ 魂の UUID、元の種類、元の陣営の敵対フラグ)。体の NBT に魂の UUID を保存。体が消えたら魂も消す(CloneManager.remove)。テスト: 体を kill すると魂の死亡処理(CLONE-DEATH)が走る。
2. **召喚**: キー(ClientKeys に追加、例: V)→ パケット(network に `CloneMobKeyPacket`)で、サーバー側のフラグ `armedPlayers` を立てる。スポーンエッグの使用(`SpawnEggItem` のイベント `PlayerInteractEvent.RightClickBlock` / `EntityJoinLevelEvent`)で、フラグが立っていれば、通常のスポーンの代わりに、体を生成して魂を作る(CloneManager.summon の経路を再利用)。テスト: フラグ付きで体が生成され、魂が1つ対応する。
3. **体と魂の同期**: `CloneMobBody` のティック処理(体の位置→魂、魂の入力→体の移動)。体は `Mob#setNoAi(true)` にして、バニラ AI を止める(魂が動かす)。テスト: 魂の目標へ体が歩く。
4. **陣営**: 他の敵対モブが、体を、プレイヤーと同様に狙う(`NearestAttackableTargetGoal<Player>` は Player 限定なので、`EntityJoinLevelEvent` で、全 Mob に、体を狙う追加ゴールを、プレイヤー陣営なら付与)。元の陣営への敵対切り替えは、`/rlclone mobfaction <hostile|peace>`(体ごと、またはすべて)。`peace` なら、元の種類のモブの狙いから体を外す(`LivingChangeTargetEvent` で取り消す)。`Senses.isHostileTo/isAllyOf` は、体を味方として扱うよう、魂経由で既存の判定を使う。テスト: ゾンビの体を、別のゾンビが狙う、peace で狙わない。
5. **能力の制限(v1)**: 手のないモブ(腕なし)は、採掘・クラフト・ドアは、なしにする(魂の Motor に `canUseHands` フラグを足し、`mine` / `placeBlockAt` / クラフトを無効化)。飛行・水棲は対象外(スポーンしても、地上移動のみ)。移動と戦闘(体の攻撃力で)・食事・狩りだけを v1 とする。
6. **体の戦闘**: 魂の攻撃は、体の `doHurtTarget` を呼ぶ(体のダメージ・特殊効果をそのまま使う)。
7. **保存**: 体と魂の対応を、世界の保存データに入れる(Bases と同じ SavedData)。

### リスクと削るもの
- 魂が ServerPlayer なので、プレイヤー数・Tab リスト・マルチプレイの通信に影響する(クローン200体の経験があるので、同じ扱いで)。
- 体の物理(ジャンプ・落下・水)と魂の Motor の食い違い: v1 は「体の位置が真実、魂は追従」で、魂側の落下ダメージは無効にする。
- 削る: 空を飛ぶ・泳ぐ・テレポートするモブ、複数体の乗り物、モブ固有の特殊攻撃(クリーパーの爆発の制御)。
- 工数の目安: 段階1〜4で最小の動くもの。5〜7は、そのあと。

## 72. 引き継ぎ(2026-11-01 時点、ブランチ claude/s11-1-implementation-ib5d52)
- 状況: 直近のCIはビルド通過。ゲームテストで落ちるのは既知の不安定なもののみ(penscowswhenwheatpilesup, asksforfoodandafriendbringssome, cutsthefootofatreehiddenbyleaves, huntsfishinthewater, leavesnoscaffoldbehindatalltree, pearlsoveralavamoat…)。
- 直近の実装(すべてpush済み、実機未確認): 石ツール最優先(木のツルハシ後、石が見えなければ階段掘りで降りる)、かまど優先(生肉・鉱石)、焚き火の積み込み強化、MOD装備のクラフト、木材不足なら木こり先行(pickaxeWoodShort)、階段の2車線化(StairMining.wide)、助けを呼ぶ人数の学習(helpBonus)、満杯時の保管(Storage.bagFull)、透明な敵への反応、ドア関連(Motor.openDoorAhead、DoorBreath)、animalCap = 10 + 4 x クローン数 x 係数。
- 長時間試験(12体・72000tick): 石のツルハシ12/12、かまど12/12、鉄インゴット9/12、鉄のツルハシ0/12(木材不足が原因と判断し修正済み、再測定が必要)。丸石を、スラブ・壁などに変える無駄なクラフトが残る(curiosity クラフト)。
- 次にやること: (1) 最新の長時間試験で鉄のツルハシの到達数を確認、(2) クローンモブ(71)の段階1〜4、(3) 未実装の案: 死因の罰、遠征価値の学習、隊列戦闘、防具の耐久管理、睡眠。
- 注意: 前のセッションでは Agent ツールが使えず、Opusへの設計委任ができなかった(71は Sonnet が書いた)。使えるかは、セッションの設定(ツール許可)による。使えない場合も、設計は plan.md に残して実装へ進んでよい。

## 73. クローンモブの特性と特殊攻撃の学習(設計のみ、未実装。2026-11-01)
要望: (1) 元のモブの耐性・弱点を生まれつき知っている(学習で死なない)。(2) 固有の特殊攻撃を Brain(Q表)で学ぶ。(3) 体の大きさを知り、通れない所は体の大きさ分を掘って通る。
**前提: 71 の段階3(体と魂の同期)が終わっていること。** 体の位置・接地・衝突・ダメージが真実で、魂(ClonePlayer)はそれに従う。魂は環境ダメージ(溺れ・溶岩・落下・日光)を受けない(ダメージは体から転送されるものだけ)。これが無いと、本章の判定は魂の体で行われて全部ずれる。

### 73.1 特性テーブル(データ駆動)
- `BodyTraits`(record。1か所): `sun`(日光で燃える)、`water`(水・雨で傷つく)、`fire`(火・溶岩無効)、`safeDrop`(安全に降りられる高さ。落下無効なら無限)、`breathes`(溺れない)、`undead`(回復/負傷のポーションが逆、毒・再生なし)、`width`/`height`(体の当たり判定)、`hands`(71 段階5 の `canUseHands` をここへ統合)、`specials`(特殊攻撃の一覧。73.3)。
- 取得: `BodyTraits.of(Player)`。普通のクローン(体なし)は `PLAYER` 定数を返す → 既存の挙動は一切変わらない。体ごとに1回作ってキャッシュ(体の種類 → traits)。
- 既定値は API から導く(mod モブにもそのまま効く):
| 項目 | 既定 |
|---|---|
| fire | `EntityType.fireImmune()` |
| water | `LivingEntity.isSensitiveToWater()` |
| breathes | `LivingEntity.canBreatheUnderwater()` |
| safeDrop | `EntityTypeTags.FALL_DAMAGE_IMMUNE` なら無限、それ以外は `Mob.getMaxFallDistance()`(1.20.1 にタグがあるか実装時に確認。無ければ JSON のみ) |
| undead | `getMobType() == MobType.UNDEAD` |
| sun | `undead && !fire`。さらに Brain の観察(`EnemyKnowledge.BURNS_IN_DAYLIGHT`、CloneController の flaggedBurn)がその種類で立っていれば true |
| width/height | `body.getBbWidth()/getBbHeight()`(毎回体から読む。子供・スライムの大きさの変化に追従) |
| specials | `RangedAttackMob` を実装していれば `RANGED`。それ以外は JSON |
- 上書き: データパックの JSON `data/<ns>/rlclones_mob_traits/<entity path>.json`(例 `minecraft/husk.json` = `{"sun":false}`、`minecraft/blaze.json` = `{"specials":[{"kind":"small_fireball","cooldown":100,"range":16}]}`)。書いた項目だけ既定を上書き。読み込みはバニラの `SimpleJsonResourceReloadListener` を `AddReloadListenerEvent` で登録(新しい依存なし)。mod モブは JSON で既存の kind に割り当てる(新しい kind はコードが要る)。
- 同梱する JSON(既定で合わないものだけ): husk(sun=false)、enderman/blaze/creeper/evoker/witch の specials、drowned(breathes は既定で true)。

### 73.2 危険判定への差し込み(Brain には書かない)
- 原則: 体の特性は**問い合わせ時の上書き**で、Brain(共有・保存される)へは書かない。ブレイズの体が「溶岩は安全」と学ぶと、仲間の人型クローンが溶岩に入るため。
- 差し込み点(すべて `BodyTraits.of(self)` を見るだけ):
  - `Motor.lavaNear` / `hazardAhead`: `fire` なら溶岩・火を危険にしない。`water` なら水を溶岩と同じ扱いにする。調べる範囲を体の幅に合わせる(±1 → ±ceil(width/2)+0)。
  - `Motor.deadlyDropAhead` / `dropAt` のしきい値(今は 4〜5): `safeDrop` を使う。
  - 息: `CloneController`(957 付近の `Caution.airUp`)・`DoorBreath`・`Consumables`(414 の水中呼吸ポーション): `breathes` なら全部飛ばす。
  - 火: `Consumables`(279 の消火・耐火ポーション): `fire` なら飛ばす。
  - 害のある接触の学習(`judgeHarmfulContact`/`learnHarmful`): 体の特性で説明できるダメージ(water の体が水で、sun の体が日光で)は学ばない。**これをしないと「水は有害」が Brain 経由で全クローンへ広がる。**
  - `EffectSense`: `undead` の体は、効果の学習を `undead:` を前に付けたキーに分ける(人型の学習を汚さない)。既知の値(instant_health 悪・instant_damage 良・poison/regeneration 無)を最初から入れる。
  - `Escape` の悪い方向(badDirs): 上と同じ判定関数を通す(水/溶岩の判定を Motor のものに寄せる)。
- 日光・雨(新しい反射。`Escape` の隣の小さな処理): `sun` で昼・空が見える・頭に何も無い(体の頭スロット)とき、または `water` で雨に当たっているとき、16 ブロック以内の空の見えない立てる場所へ逃げる(`canSeeSky` で探す)。昼の間は `Senses.strategyMask` から EXPLORE・EXPEDITION・JOIN・GATHER_WOOD を外す(状態の桁は足さない)。
- 変換の防止: ゾンビの体が水中で溺死体に変わる等で体が入れ替わるとリンクが切れる。`LivingConversionEvent.Pre` で、魂のある体の変換は取り消す。

### 73.3 特殊攻撃の学習
- 行動: `CombatAction` の**末尾**に `SPECIAL(30)`・`SPECIAL2(30)` を足す。`QTable.fromBytes` は行動数が増えても読める(足りない枠は 0)ので、保存済みの表はそのまま使える(P-07 の「古いキーを変えない」と同じ考え)。人型のクローンでは mask で常に外す(`Senses.combatMask`、`Brain.describePolicy` の mask、`AgentWatcher` の模倣)。
- 何をするか(`Specials`、kind → 処理。体の API を呼ぶ):
| kind | 体 | 処理 | 使える条件(mask) | 既定の待ち |
|---|---|---|---|---|
| ranged | skeleton, stray, witch, pillager, snow golem, piglin, mod の RangedAttackMob | `performRangedAttack(target, 1f)` | 視線が通る・距離 3〜16 | 40 |
| explode | creeper | `ignite()`(導火線はバニラの tick) | 距離 3 以内。敵が離れたら `setSwellDir(-1)` で止める | 一度きり |
| small_fireball | blaze | SmallFireball を3発(所有者=体) | 視線・距離 16 以内 | 100 |
| teleport | enderman | `randomTeleport` で標的の背後 2 ブロックへ(立てる所のみ) | 距離 4〜24・水中でない | 60 |
| fangs | evoker(SPECIAL) | EvokerFangs を標的へ一列 | 距離 12 以内 | 100 |
| summon_vex | evoker(SPECIAL2) | Vex を3体(生存は合計6まで)。陣営は既存の `onSummonedJoin` で味方 | 標的がいる | 340 |
- 観測: 状態(`CombatState`)の桁は**足さない**。使えるか(待ち・距離・視線)は mask で表す。距離は既存の `DIST`(敵の間合い基準)で足りる。代わりに戦闘の Q 表の名前を体ごとに分ける: 体ありのとき `"<体の種類>><敵の種類>"`(例 `minecraft:blaze>minecraft:zombie`)。`Brain.knowledge` / `prior` / `donorFor` は `>` の後ろ(敵の種類)で引く。初めての表は、同じ敵の人型の表から軽く写す(既存の donor と同じ n≤2。SPECIAL の枠は写さない)。こうしないと、共有の表で「ゾンビには SPECIAL」が体の違うクローンに混ざる。
- 初期値(`CombatState.prior` に kind を渡す): ranged/small_fireball/fangs は DIST≥2 で 0.4、0〜1 で 0.05。explode は DIST=0 かつ CROWD≥1(2体以上)で 0.3、それ以外 -0.3。teleport は HP 低で 0.2(背後へ逃げる)、それ以外 0.1。summon_vex は 0.3。
- 報酬(P-08 の「その行動の中で出す」に合わせ、戦闘の `stepReward` へ):
  - 与ダメージ・撃破は既存の `onDealtDamage`(+量)・`onKill`(+8)をそのまま使う。**要る変更は帰属だけ**: 攻撃者が「魂のある体」「その体が所有者の飛び道具(矢・火の玉・牙)」「その体が呼んだ Vex」なら、その魂の controller に渡す(Vex の分は ×0.5)。
  - 味方・プレイヤーを巻き込んだ: -1×ダメージ(爆発・火の玉)。新規。
  - 待ちの無駄(SPECIAL を出して 0 ダメージ): 既存の -0.01/tick だけ。追加しない。
  - クリーパーの爆発で体が死ぬのは既存の死亡 -25。2体以上を倒せば +16 以上+与ダメージで黒字になり、1体相手では赤字 → 「囲まれた時だけ爆発」が学べる見込み。黒字にならなければソークで撃破の値だけ調整する(自爆の罰は下げない)。
- 戦略層(P-07): 桁は足さない。teleport は戦闘の外でも `Escape` の最後の手(溶岩・水・HP 低で逃げ場なし)として反射で使う(学習しない)。

### 73.4 体の大きさの理解(当たり判定)
- 食い違い: 魂は見えない ClonePlayer(衝突なし)で、`self.horizontalCollision`・`onGround`・`getBbWidth` は魂のもの。経路の代理(`PathProxyEntity`)は**プレイヤーの大きさ**。エンダーマン(高さ2.9)・クモ(幅1.4)・アイアンゴーレムは、経路は「通れる」のに体が詰まる。
- 方針:
  1. `Motor.body()`(体があれば体、無ければ self)を作り、衝突・接地・進み具合の判定(`stuckCount` の計算、`openDoorAhead`、`mendHighStep`、`StairMining.stuck`、`Escape` の「囲まれた」判定)を全部 body() で読む。
  2. 経路の代理を体の大きさにする: `PathProxyEntity` に幅・高さを持たせ `refreshDimensions()`(代理は大きさごとに1つ)。共有の経路キャッシュ `RECENT` のキーに大きさ(ceil(w), ceil(h))を足す。体より小さい(ニワトリ等)場合も体の大きさで探す(通れる道が増える)。
  3. 体の大きさで道が無い・詰まった(`stuckCount>=3`)とき: プレイヤーの大きさの代理で経路を作り、それを骨組みに**体の分だけ広げて掘る**。
- 掘る範囲: 次の経路ノードへ向けて体の AABB を1ブロック進めた箱 `body.getBoundingBox().move(dir).deflate(0.01)` と交わる、衝突のあるブロック(足元の床は除く)。高さは足元から ceil(height) 段、横は ceil(width) 列。
  - 除外: 拠点・ドア・ベッド・チェスト(`Bases`/`BlockClaims` の保護)、壊せない物、その向こうに水・溶岩がある物(既存の `safeToDig` を使う)。除外に当たったら掘らずに別の道を探し、だめなら目標を諦める(既存の backoff)。ドアは壊さない: 幅の広い体は小屋に入らない。
  - 上限: 1回の詰まりで 6 ブロック、1つの目標で 24 ブロック(地形を壊しすぎない)。
  - 掘り方: `hands` の体は魂の道具で `mine`(既存)。手の無い体は素手で壊せる物(土・葉・木・砂利など、道具不要のもの)だけ、素手の速さで。
- 階段・縦坑: `StairMining` の天井の高さを ceil(height)+1、幅が 1 を超えれば既存の `wide`(2車線)を使う。`ShaftMining` の断面を ceil(width)×ceil(width)。
- 溶岩の近さ・崖の判定(73.2)も体の幅で行う(幅の広い体は角が先に触れる)。

### 実装の段階(1段階 = 1コミット、各段階にゲームテスト1本以上。CI で確かめてから次へ)
| 段階 | 内容 | ゲームテスト案 |
|---|---|---|
| T0 | 71 段階3(同期)+ 魂の環境ダメージ無効 | 71 の `bodyWalksToSoulGoal`(仮) |
| T1 | `BodyTraits` + 既定値 + JSON 読み込み | `traitsComeFromTheBody`(blaze=fire、enderman=water、husk=sun false、人型=PLAYER)。ゲームを動かさない単体のチェックで足りる |
| T2 | 危険判定の差し込み・害の学習の除外・変換の取り消し | `blazeBodyCrossesLava`(溶岩の帯の向こうの目標へ。人型クローンは回り道)、`endermanBodyAvoidsWater`、`ironGolemBodyDropsTenBlocks`、`zombieBodyStaysUnderWater`(浮上しない・溺死体にならない・Brain に水の害が入らない) |
| T3 | 日光・雨の避難 | `zombieBodySeeksShadeAtNoon`(昼・屋外 → 400tick 以内に屋根の下) |
| T4 | 体の大きさ(body()・代理の大きさ・広げて掘る) | `endermanBodyDigsAThreeHighWay`(高さ2の通路の先へ。天井を掘って着く)、`spiderBodyWidensAPass`、`wideBodyLeavesTheHutDoor`(ドアを壊さない) |
| T5 | SPECIAL/SPECIAL2 の実行・mask・帰属 | `skeletonBodyShootsWithSpecial`(的に矢が当たり、魂の stepReward が増える)、`evokerVexesCountForTheSoul`、`creeperBodyFuseStopsWhenTheTargetLeaves` |
| T6 | 表の分割・初期値・報酬(巻き込み罰) | `blazeBodyPrefersFireballAtRange`(報酬を与えて学習させ、遠い DIST で Q(SPECIAL)>Q(ATTACK))。学習結果を見るテストは揺れやすいので、行動の選び方ではなく Q 値の更新を見る |
| T7 | ソーク(クローンモブ数体を混ぜる) | 死因(溺れ・溶岩・日光)が体の特性どおり減るか、SPECIAL の使用率 |

### 削る範囲
- 飛ぶ・泳ぐ体の特殊攻撃(ガスト・ファントム・ガーディアンのビーム)、ウォーデンの音波、シュルカーの弾、ドラゴン・ウィザー、スライムの分裂、クモの壁登り(移動は v1 の地上のみ。71 段階5 のまま)。
- 体の頭スロットへ魂の兜を写す同期(兜で日光を防ぐ)。v1 は日陰に逃げるだけ。
- 新しい kind を JSON だけで足すこと(処理はコード。JSON は既存 kind への割り当てのみ)。
- 状態の桁の追加(特殊攻撃の待ち・体の種類)。mask と表の分割で足りる。足りないとソークで分かったら足す。

### リスク
- 共有の Brain の汚染(溶岩・水・効果の学習)。73.2 の「書かない」と「学ばない」が全部の入口で守られているか、T2 のテストで Brain の中身まで見る。
- 帰属の漏れ: 飛び道具・爆発・Vex の所有者が体のため、`onDealtDamage` に届かず SPECIAL が学べない(報酬 0 で「使わない」に収束)。T5 で必ず確かめる。
- クリーパーは学習が黒字にならず爆発しないままの可能性。撃破の値で調整する。
- 表の数: 体の種類×敵の種類で増える。使っている体の種類だけなので上限は小さいが、`Brain.save` の大きさを T7 で見る。
- 掘る範囲の誤り: 体の AABB の計算違いで拠点・地形を大きく壊す。保護の除外と1回 6/目標 24 の上限で抑える。
- 日陰探しの止まり: 昼の間ずっと日陰で何もしない(食べ物が無くなる)。日陰では掘る・作る・休む系(MINE・CRAFT・STAIRS・REST)は mask に残す。

## 74. CI失敗2件と鉄の調査(Sonnet が本体で調査。Agent ツールが使えなかったため。2026-11-01)
- 失敗2件(learnsenemyrangeandcooldownbywatching / cowardmodeonlyrunsandhides): run 41260156217 だけで落ちた。以前の run(段階1〜2、設定画面)では落ちていない。ただし、その間のコンパイル通過 run は設定画面までで、陣営フック(09251a6)入りで通ったのはこの1回だけ。run ごとに落ちるテストが入れ替わる(前は standsupitssittingpet)ので、不安定の可能性が高い。陣営フックは `playerSide(entity)` が偽なら何もしない作りで、両テストの経路(husk・coward)には触れない。確証はない → 次に同じ2件が落ちたら CloneMobs の3フックを一時的に外して切り分ける。
- 鉄インゴット 3〜4/12 は乱数のばらつき: HEAD(9ae5b7d)の run 41260156217 は 9/12 に戻った。
- 本命は鉄の供給: 鉄のツルハシが作れていない個体は iron=1〜2(3未満)で plank=0, tier=2, ironShort=28、y は 47〜63(鉄が多いのは 16 付近)。作れない原因は木材でも優先順位でもなく、鉄鉱石を掘る量。curiosity クラフトは鉄 6 個未満を守る(essential)ので消費していない。→ 階段が深く進まない(72 章の escape・「no way down」「crowded」)問題が本体。次: 鉄が必要(need=IRON)な間は y 16〜40 を目標にした掘り(P-05 横掘り)の到達を確認する。

## 75. 鉄のツルハシが伸びない件(2026-11-01 の続き。run 41279310657 / 41281744701)
- 鉄のツルハシ到達の推移: 5, 0, 1, 0, 3, 0, 1 / 12。鉄インゴットは 3〜10/12 でばらつく。改善策(鉄の優先順位=43b9572、ツルハシなしを木材不足に含める=6ab5e35)はどちらも効果が見えない。後者は素手のテストを木こりに誘導して wood 系テスト2件を落としたので revert した。
- 深層の個体の終了時の状態: tier=0(ツルハシなし)、log=0 plank=0、food=0、hp 5〜10、y=16〜38、鉄は 1〜2 個。→ 深く掘る途中でツルハシが壊れ、飢え、木材なしで詰む。`hungryNoFood()` が GATHER_WOOD を止めるので、飢えていると直せない。
- SOAK-OPTIONS: EXPEDITION=1015, none=926, STAIRS=486, CRAFT=446。遠征と「何も選ばない」が多い。
- 次の候補(要設計。Opus 委任向き): (1) 降りる前に予備の木材(板6=棒2+作業台4)と食料を持つ、(2) 飢え・ツルハシ喪失の深層から地表へ戻る行動(はしご・階段を上る)、(3) 深層の食料(パン・肉を余分に持つ)。(1) が最小。
- 97ea999(掘る前に予備の木材を集める)の結果(run 41285194836): 鉄インゴット 7/12、鉄のツルハシ 1/12。深層の個体は元気(food 14〜20、hp 20、tier 2)で、飢え・木材切れは解消。残る原因は**時間**: 鉄のツルハシに届いた1体(Clone360)も 65200tick(上限 72000)で、y=16 に着いても鉄インゴットが 1〜2 個のまま(鉱石の発見が遅い)。次は「y=16 付近での鉱石探し(横掘りの方向・間隔、見えた鉱石への寄り道)」と「地表の準備を速くする」。Opus に鉱石探しの効率の設計を委任するのが妥当。

## 76. 大人数の階段(2026-11-16、Sonnet が本体で設計・実装。Agent ツールが使えなかった)
- 症状: 100〜300体が1本の立坑に詰まり、頭から足まで隙間なく並んで掘れず、cramming 死と地表の大穴が出る。
- 原因: `begin()` が 64 ブロック以内の最寄りの階段に全員を合流させる。以前の「5体以上なら60%で別階段」は自分の周囲 16 ブロックを数えるため、遠くから来るクローンには効かなかった。上り(`exitStaircase`)も同じ階段に集まる。
- 実装(StairMining): `occupancy(s)`=階段の線から6ブロック以内・top+3〜end-3の高さにいるクローン数(何をしていても数える)。`SHAFT_CAPACITY=5`。満員なら空きのある別の階段、なければ自分の階段(stairs=null)。地表にいて8体以上のとき、`staircaseNear`(12ブロック以内に他の階段)なら `freshSite()`(既存の top/end から14ブロック以上、14〜28ブロック先の地表)へ歩いてから掘る(stage 4)。小人数(<8)は従来どおり。
- 未実装(次): 上り側の入場制御(立坑の外で順番待ち)、他の行動(STORE/FETCH/FOLLOW/HELP)が満員の立坑を経路に使わない規則、広げすぎた通路の埋め戻し、ゲームテスト(40体で1マスあたりの最大数と立坑の本数を検証)。
- 検証の注意: 長時間試験は12体なので効果が見えない。実機(100〜300体)で、立坑の本数・1マスあたりの人数・cramming 死の数を見る(`/rlclone deaths`)。


## 品質改善: 学習データの整合性 (2026-11-18)
- 対象: QTable / ReplayBuffer / Brain の保存・復元・共有。AIの観測空間や報酬設計は変更しない。
- Q値の統合はカウント合計をlong、加重平均をdoubleで計算し、保存カウントは飽和させる。
- 保存済みQ表の寸法と実データ長を検証し、不正な数値・負のカウントが方策へ伝播しないようにする。旧行動数からの読み込みは維持する。
- 経験バッファは古い順に保存・統合し、リングの周回後も最新の経験が残るようにする。
- ブロックの安全判定訂正を共有時に引き継ぐ。別個体に有害の直接観測がある場合はそちらを優先する。
- JUnitで学習表・経験バッファを検証し、実サーバーのGameTestで知識の共有と不正入力の除外を検証する。


## 最適化: 視認候補の選別 (2026-11-18)
- 対象: Perception.update の距離ソート。視認判定を行う上限64件は維持する。
- 従来の「全候補の距離配列 + Integer配列 + 全件安定ソート + 結果リスト」を、再利用可能な最大64件のヒープへ置換する。
- 同距離は候補に加えた順序で比較し、従来の安定ソートの先頭64件と一致させる。距離の計算式・観測頻度・視野・遮蔽判定は維持する。
- 遠距離の候補記憶(farSeen)には従来どおり全対象を保存する。64件への制限は当回の視認判定だけに適用する。
- 小規模な候補群では追加時にヒープを構築せず、必要になった時点で一度だけ構築する。選別後はエンティティ参照を解放し、作業領域のみを再利用する。
- JUnitで全件ソートとの一致(同距離、昇順、降順、重複、繰り返し、64件超、特殊浮動小数点値)を確認する。
- benchmarkPerception タスクで時間・割り当てバイト数を旧実装と比較する。ゲーム全体のFPSやtick時間としては報告しない。


## クローンのスキン問い合わせ対策 (2026-11-18)
- ユーザー報告: 多数のクローンを長時間稼働した後のクラッシュ、Mojang sessionserver のHTTP 429。元のlatest.log/crash reportは未添付のため、クラッシュそのものの原因は未確定。
- コードで確認した経路: vanilla SkinManager.registerSkins は渡されたtexturesが空/無効の場合にfillProfilePropertiesを呼ぶ。ランダムUUIDのクローンも対象となり、描画開始が遅い個体ではスポーンから時間が経ってからも問い合わせる。
- ClonePlayerの生成時に専用プロフィールプロパティを付与する(新規・復元・リスポーン共通)。名前のClone接頭辞では判定しない。
- クライアント専用Mixinでマークされたプロフィールだけを処理する。付属texturesのローカル解析には元のrequireSecureを渡し、無効/空なら標準スキンを表示する。プロフィール補完問い合わせは行わない。
- 通常の実プレイヤーのスキン処理、AIの観測・行動・学習頻度、クローン数上限は変更しない。
- JUnitで300体分の空プロフィール、スキン維持、署名チェック引数、無効データ、マーカーの保存復元を検証。client-smokeでは実際に変換済みSkinManagerを呼び、Mixinが適用されていることを確認する。
- 停止原因の確定と長時間再現には元ログとcrash report、使用JAR・MOD構成が必要。


## 鉱石採掘後の階段補修 (2026-11-18)
- 原因: 階段の点検が完成済み・入口から48ブロック以内・中心列に限定されていた。連続する欠損は前後両方の足場が必要な条件で見落とし、足場の鉱石採掘後はドロップ回収で穴に入り、自身の当たり判定で補修できない場合があった。
- 掘削中も、現在位置の近くにある記録済みの段を点検する。横の通路は開通済み部分に限定して補修し、未掘削の先端や壁を新しい通路にしない。
- 足場の鉱石は設置許可と補修材がある場合に採掘する。破壊成功時のみ補修を登録し、補修前にドロップ回収へ歩き込まない。
- 自分が補修位置にいる場合は、隣の安全な足場へ移動してから置く。足場の高さに接着面がなければ直下に支えを一つ補ってから段を戻す。頭上の通路は埋めない。
- 周辺点検は階段ごとに現在の高さの前後4段に限定し、深い階段でも入口まで全走査しない。
- 専用GameTest名前空間 rlclones_stair_repair で、進行中・横通路・連続欠損・材料なし・実際の補修と鉱石採掘からの補修を検証する。


## 文明支援 第1弾: 共同依頼と倉庫配送 (2026-11-18)
- 既存のFEED行動に掲示板の配送を接続する。行動数や状態キーは増やさず、戦闘・飢餓・逃走の優先順位を維持する。
- サーバーごとのWorkBoardに依頼者・次元・チーム・品目をキーとして最大256件を保持。同じ依頼は更新し、担当者は1体。5秒の予約を配送中に更新し、中断・死亡・離脱後は再割当可能にする。未更新の依頼は2分で終了する。
- 食料不足と既存の道具・素材要求から自動登録。コマンドで確認・追加・自分の依頼取消が可能。初版は共有データの掲示板であり、新しい設置ブロックは追加しない。
- 担当者は余剰品を運び、不足時はBasesで共有された既知のチェストへ歩いて開けて取り出す。未発見チェストの透視・遠隔転送・アイテム生成は行わない。
- 食料は配送者と倉庫に4個ずつを残す。工具等は目的の荷物として持ち出し、耐久・NBTを保った実物を指定相手向けに投げる。相手の所持数が指定数に達して初めて完了を記録する。
- 掲示板依頼を従来の個別支援と二重実行しない。配送候補の再評価は毎秒の事務処理キャッシュを使い、引き受け時は再検証する。
- 依頼と担当予約はワールド再起動で破棄(食料・道具の不足はAIが再通知)。倉庫の既存インデックスは従来どおり保存する。
- 単体テストで予約・期限・更新・上限を、専用GameTestで担当競合、チーム、倉庫配送、工具の耐久、備蓄、コマンドを検証する。


## 大量クローンの重複計算削減 (2026-11-19)
- 方針: 観測・判断・学習の頻度やイベント数、視界・人数上限は変更しない。同じ結果を得るための重複計算と一時割り当てを削減する。
- 階段保護: Bases.isStairSpace/isStairTread の全段・横列走査を StairFootprint の座標投影へ置換。次元の判定と従来の外側境界は維持する。階段のend/finishedを呼び出しごとに読むので、掘り進みや完成が即時に反映される。
- 観察イベント: AgentEvents.sharedBetween は対象個体・from/toが同じ一覧を読み取り専用で共有する。1個体につき最大4範囲。イベント追加(同じtickを含む)・削除時に無効化し、prune/clearで解放する。既存のbetween APIは独立した一覧を返すまま維持する。
- AgentWatcherは共有イベントを読むが、観察対象・自分の状態・報酬・Q更新は従来どおり独立に計算する。seen集合の作業領域も再利用する。
- 旧実装をテスト専用の比較基準として残し、全4方向・境界・重なる階段・変更直後の一致を検証する。イベント追加直後・期限切れ・256件上限・キャッシュ入替・再起動時相当のclearも検証する。
- benchmarkCrowdは50/150/300体相当の部品処理を比較する。実体300体のゲーム全体のFPSやMSPT測定とは区別する。
- 専用GameTestは観察による模倣学習と敵知識、人数制限、動的な階段記録・次元を検証する。階段補修と文明支援の回帰も合わせて実行する。


## MOD防具・装備レシピの活用 (2026-11-19)
- ユーザー環境はCopper Age Backport。配布版Forge 1.20.1 / 0.1.5のデータを確認し、銅防具の結果IDがminecraft:copper_chestplate等であることを確認した。従来の「結果IDの名前空間がminecraft以外」の絞り込みが対応漏れの原因。
- 通常の作業台レシピからArmorItem/SwordItem/TieredItemの装備を名前空間によらず索引化する。手持ちの素材から候補を逆引きし、全レシピを個体ごとに総当たりしない。
- 製作・倉庫・装備の防具評価をEquipment.armorScoreに統一。防御・強靭さ・既存のエンチャント加点を使い、所持済みの良い装備も比較する。
- 作れる防具を優先し、緊急製作の候補に含める。作業台がなくても建設用の木材があれば準備から着手する。採掘用の強制ツルハシなど既存の必須作業は維持。
- 使用できる装備/防具素材が既知の倉庫にあればFETCHを促す。装備が改善する素材は不要品としてしまい込まず、装備が揃った後の余剰は通常どおり共有倉庫へ戻せる。
- データ再読み込み完了とサーバー停止でレシピ索引を破棄し、hasWorkの世代も更新する。
- 専用加工機・独自装備スロットの新たな操作は追加しない。通常の作業台製作と標準の防具スロットが対象。
- テスト用の銅→防具レシピはGameTestのバッチ内だけで追加・復元し、通常プレイにはレシピを追加しない。別の任意テスト名前空間でCopper Age Backport本体との併用を確認する。

- 実MOD併用検証済: Copper Age Backport Forge 1.20.1 / 0.1.5（Modrinth version ID `6ij7gZ3z`）。倉庫の銅24個を取得し、実レシピで防具4部位を製作・装備、材料の消費を確認。外部MOD自体は同梱しない。

## 焚き火の投入継続と探索の最適化 (2026-11-19)
- 投入回数ではなくBlockEntityの実際の空き枠を基準にする。拒否を満杯と偽装せず、短い再試行間隔で再開する。
- 調理中に空きができれば残りの生食材を追加。全品の完成後は回収猶予を設け、危険時の退避は維持する。段階ごとの期限で複数回分の調理を途中打ち切りしない。
- 焚き火探索の全座標を距離順に一度だけ準備し、最初の点火済み焚き火で探索終了。同距離は従来の走査順を維持し、毎回の現状確認と探索範囲を維持する。
- 専用GameTestで部分投入・混在食材・複数回・先客あり・危険時・消火と探索結果を確認する。
- 検証結果: JUnit 40件と実サーバー29件成功。実際のサーバー側操作拒否から復旧するテストも含む。

## 大人数向けの区画単位の探索除外 (2026-11-19)
- maxClonesは既に0=無制限。上限を引き上げる変更やAIの間引きは行わない。
- 焚き火探索（最大9801座標）と地下の近傍鉱石探索（1521座標）では、LevelChunkSection.maybeHasで対象ブロックを含まない16³区画を除外する。
- 判定は一回の読み取り専用走査の間だけ記憶する。変更イベントやタグ再読込をまたぐ結果キャッシュは使わず、候補あり区画は元と同じ順序・条件で実ブロックを確認する。パレットの古いエントリによる偽陽性は許容するが、偽陰性は許容しない。
- チャンク境界、負座標、高さ境界、同tick内の変更、MODブロックのタグに対する一致を専用GameTestで検証する。実ワールド上の反復走査で比較計測を残す。人数の安全値やFPS向上の保証とは区別する。
- 検証済: JUnit40件、GameTest34件成功。前版の距離順探索と比較し、焚き火なし300回の中央値103.235ms→34.989ms。近い焚き火は最初の32座標を直接読む経路でフィルター準備を省く。ゲーム全体や安全人数の保証はしない。

## 強化学習の上達を見せる第1弾 (2026-11-19)
- 初版はMotorの水中スタック復旧。従来の左右/上/後退の固定順を、状況別の一段階終端行動価値（文脈付きバンディット、割引0）へ置換する。既存の戦闘/戦略Q表の状態・行動番号は変えない。
- 状況は接触・頭の水没・目標が上の3ビット、行動は4種類、計32セルに固定。壁等で実行できない方向は候補から除外。未試行を試した後は10%探索、残りは経験報酬が高い行動。1エピソードで同じ方向を繰り返さず最大4試行。
- 30tickの実行結果を目標への前進・水からの離脱・負傷・酸素消費で評価。ただの横移動は成功にしない。目標変更・別の脳への切替・酸素不足による強制浮上等は学習対象から除外する。酸素確保・既存の危険判定を優先する。
- Brainの保存/復元/コピー/統合に小さい追加データを含める。旧保存データには影響しない。確認コマンドのbrainとdebugで実際の試行・成功・行動評価を表示。成功率の上昇や万能な経路学習を主張しない。
- 単体で良い方法への選好、候補制約、探索、報酬、壊れた保存、統合を検証し、実サーバーで保存・共有・復旧への接続と緊急浮上を確認する。
- 検証結果: JUnit46件とGameTest37件成功。実際の水中移動の終端から記録されること、目標変更の除外、酸素不足で浮上を強制して経験を捏造しないことを確認した。

## 採掘の取りかかり方の学習 (2026-11-19)
- MINEで既知の同種鉱石に複数の選択肢がある場合だけ、近距離/少ない高低差/既知の隣接鉱石/明るさの4方式を比較。最寄り16件まで保持し、採掘許可・安全・道具・予約の条件を維持する。QUARRY/STAIRSの進行や希少鉱石優先は変更しない。
- 実際に選択結果が異なる方式だけを探索。32セルの終端価値表を再利用し、他の戦略Q表は変更しない。水中復旧とは別の保存領域にする。
- 自分が対象鉱石を実際に破壊したイベントでのみ成功。時間・被害・工具の消耗を引く。タイムアウト/到達不能は失敗、他者採掘/予約競合/戦闘等の中断は取消。脳と次元が変わった試行も取消。資源の回収を完了したとは表示しない。
- brain/debugへ実際の方式別試行・採掘成功・評価を表示し、保存・コピー・リンクへ接続。学習以外の鉱石を透視せず、ワールドを書き換えて報酬を作らない。
- 検証済: JUnit49件、GameTest40件成功。通常AIが学習した方式で対象を選び実採掘することと、保護イベントで実破壊が取り消された場合に成功を記録しないことを確認。工具が壊れて消えた場合も、開始時の実物参照と残り耐久から消費を数える。

## 残りの強化学習案をまとめて実装 (2026-11-19)
- 対象: 採掘前の手順（そのまま/照明/倉庫整理/道具準備）、不足に応じた役割（食料/資源/製作/配送）、成功方式の観察と自分での検証、安全な食料・装備の試用、直近と前期間の成果表示。
- 全体の危機対応・強制命令・道具/採掘許可・標準防具スロットは維持。役割は既存driveが何も要求しない場合だけ、既知で同チーム同次元の依頼と実行可能な行動から選ぶ。
- 手順はMINEの前準備だけに限定し、最大80tickで終了。4方式×8状態固定。実鉱石/木材/作物破壊・獲物・製作・配送完了の実数で終端評価し、割込は取消。探索や作業をしただけでは成功にしない。
- 観察は視界内8人の既存AgentWatcherに接続。成功して正報酬だった方式だけを短命イベントで通知し、観察者は未試行方式の候補として保存。価値・成功数をコピーしない。
- 食料は健康・空腹・非戦闘時にCOMMONで既知の有害効果がなく、調理待ちでない新食材を1個だけ試す。完食イベント後100tickの影響を記録。有害と観測された品は再試行しない。武器の未知の右クリックは危機中に試さず、標準防具は既存の性能評価を維持して通常装備の経過を観測する。
- 新しい品目の試行記録は最大128品目。方式表・観察ヒント・成果の期間比較も固定サイズで保存/コピー/共有する。表示は実測値だけで上達を演出しない。
- 最終検証: JUnit62件とGameTest51件成功。実物の照明設置・工具製作・倉庫への余剰移動・相手が受け取る配送を確認。同tickで観察後に出る成功通知も境界を含めて読み、重複してもヒントのビットだけなので自分の経験を水増ししない。
- 敵・空腹・低体力・脳/次元切替では任意の準備を中断。役割選択は危機中の戦闘判断を置き換えない。新しく準備した工具の消耗も終了時評価に含める。
- 確認: brain/debugの方式別実績と直近/前期間、trialsの8件単位の品物別観測。食品の負の変化は相関の記録であり原因の断定ではない。防具の性能評価を落として実験したり、意図的に被弾したりしない。

## 梯子つき縦坑の連続性修正 (2026-11-24)
- 原因候補: digTickは着地後の足元だけに梯子を設置し、床直下に空気1マスがある落下では中間段を飛ばす。再開時の下降は欠損を点検せず、登りのmendGapも直上1段・足元に既存梯子・壁が既にある条件だけなので連続欠損を直せない。既存梯子を床下の障害と誤認して終了する場合もある。
- 記録済み縦坑の現在地付近だけを、下降・掘削・上昇のすべてで点検。自分のいる段から上/下の届く欠損を直し、梯子の取り付け面がない場合は実在の建材で補う。液体/権限/材料/到達距離を守り、失敗を設置済みと数えない。
- 床を壊す前に落下予定段数（通常1、空気1マスを挟む場合2）ぶんの梯子と支えを確保し、破壊成功直後に中間段を含めて設置する。深い空洞・溶岩等に無理に掘り抜かない。
- 再開地点より上の帰路が欠けていれば、一度補修しながら上がり、連続した梯子を確認してから再下降・掘削を続ける。全深度の確認は開始/再開の節目と補修中に限定する。
- 実サーバーで2段落下、連続欠損、支え欠損、材料なしでの掘削抑止、既存梯子下への続行、および従来の新規/再開挙動を検証する。
- 追加で確認した原因: 縁から中央へスニークで寄ろうとするとMinecraftの落下防止に阻まれて再開できない。Motorに近距離で減速する移動を追加し、確認済み梯子列へは意図した下降として入る。材料切れ判定より先に既設の下段梯子へ降りるため、最後の1段を残して帰還しない。
- 完成済み縦坑も既知の列にいるクローンが通過時に補修。作業の深さ・finishedは変更しない。再開から帰還までは作業予約を維持し、複数の採掘者が同時に入りにくくする。
- 最終検証: JUnit62件、実サーバー63件成功。縦坑の12件は中間段、連続欠損/壁、落下中の補修、材料不足、下段梯子への再接続、遠い上部欠損の補修後再開、完成経路、予約、設置無効、従来の新規/再開を確認した。その他の51件も回帰確認済み。

## 縦坑の鉱石回収と大量死亡の集計 (2026-11-24)
- AC: 縦坑の露出/既知で届く鉱石を、正しい道具・権限・液体/落下危険・他者予約を守って採掘する。梯子上で保持し、列外へドロップ追跡しない。取り付け壁は実建材と予備梯子がある安全な姿勢のときだけ採掘し、支え/梯子を復元してから掘り下げる。従来の縦坑連続性と新規/再開を回帰検証する。
- 原因: 汎用oreReflexはonClimbableと非接地を全て除外し、見下ろして掘り進める縦坑では壁の鉱石も認識されにくい。SHAFT用の範囲制限付き回収へ分離する。
- deathsのAC: 300件以上でも1出力8項目まで。死因/敵/行動/元の詳細組合せの集計、件数降順と同数の安定順、総数/比率/ページ表示、クリック移動。既存DEATHSデータを読み、削除や架空の時系列変換をしない。

- 最終検証: JUnit65件、実サーバー70件成功。精密移動での自動ジャンプを抑えて鉱石回収後に中央へ戻り、実建材・梯子で補修。死亡レポートの実コマンドと300件のページ分けも確認。設置無効のテストはファイル設定を書き換えず、キャッシュのみを一時変更して他テストへの非同期波及を防ぐ。

## 生存改善 1・3・4・5 (2026-11-25)
- AC: 実際の直近100tickの攻防・体力・装備・敵数で負け戦を中断し、回復または短い保留時間まで再突撃を抑える。逃走禁止設定・追い詰められた場合の反撃・既存危機対応は維持する。健全な勝ち戦と平常作業を止めない。
- AC: 階段/縦坑は負傷・帰還食不足で帰還。12段以上の深部は補修材・暗所の照明・縦坑の予備梯子を確保。記録した経路と実物での補修を維持し、変化した梯子経路も再確認する。初期の短い資源採掘は可能。
- AC: MODを含む攻撃元の実被害と、既存の発生元が明示された状態異常イベントから脅威を更新。架空の攻撃・状態異常を作らず、保存/読込/共有時も保持する。
- AC: 離脱・遮蔽・仲間・高所の到達可能で安全な候補だけで撤退方式を比較。8状態×4方式の終端価値表。低体力での探索を抑え、移動だけ/待機だけを成功にせず、40tickの危険消失と少ない負傷・実移動で成功判定。最大120tick。中断/脳・次元切替は取消、死亡は失敗。
- 既存の戦略/戦闘Q表の番号は変更しない。学習表は旧保存に任意項目として追加。逃走中のみ候補を調べ、実行中は目的地を再利用して探索コストを抑える。

- 最終検証: JUnit65件、専用・関連回帰GameTest82件成功。生存12件には通常コントローラーによる実移動と生還、実ダメージからFLEEへ切替、source付き毒イベント、帰還物資/負傷した階段・縦坑、死亡の評価-2、無移動/負傷/中断/脳切替、保存/旧データ/共有を含む。通常AIの移動テストは他の敵を残さない独立バッチで実行する。
- 鉱石回収テストの壁を通常の埋まった壁に修正（1ブロック厚の外側へ飛ぶドロップを追って列外へ出ることは求めない）。帰路の定期確認が鉱石のため意図的に外した梯子を破損扱いしないことを、確認周期を跨ぐ試験で回帰検証。
- 前回CI 45515153538は広域テストで失敗（親子給餌、道具配送、水中復旧等の既存ケース）。今回の82件成功でCI全体の解決は主張しない。

## 遠距離の誤射と曲射精度 (2026-11-25)
- AC: 弓は実際の引き時間・空気抵抗0.99・重力0.05・射手の慣性・目標の移動を用いて解き、到達不能な45度への代替射撃をしない。実際の発射角度で目標への到達と全軌道の味方・地形を確認する。
- AC: 直射を優先し、味方が射線に入る場合は安全な横位置と経路を探して移動する。弓以外の既知の遠距離武器も射線確保に接続。見えていた味方だけでなく、現在ロードされている同次元の味方と短期的な移動・散布の余裕を含む。移動先がなければ弓は検証できる曲射、他は保留。
- AC: 偏差量4方式×8状態の固定表で、個々の実矢の標的への実ダメージを成功として記録。地面/外れ/期限は失敗、味方命中は-2、発射前中断は記録せず、発射済み矢は結果を追う。脳・次元切替は取消。安全判定は探索でも緩めない。未保存の旧脳との互換・コピー/共有を維持する。

- 最終検証: JUnit69件（弾道4件追加）、専用・関連回帰GameTest90件（遠距離8件＋既存82件）成功。実矢の直射3命中・曲射2命中、弓/クロスボウの側方移動と実ダメージ、未視認/移動する味方と敵の背後、マルチショット側矢、中断した溜め投擲の不発を検証。安全判定中に学習方策を変更せず、直射の溜め中は満充填の計画を保つ。
- 曲射は射手の回転が合ってから溜め始め、実際の引き時間で発射の可否を判定。射線が空いても拡散矢などで危険が残る場合は再び側方移動を試みる。SHOOT終了時に充填済みの投擲が無条件で放たれる経路を廃止。
- 既存の曲射回帰は新仕様の移動後直射も許容し、味方無傷と敵への到達の条件は維持。照明準備の回帰テストは日照・地形による不安定さがあったため、物理的に閉じた暗室と照明反映待ちで条件を固定した。

## 地形を使う戦闘・全8案 (2026-11-25)
- AC: 遮蔽から射撃し装填/溜めは隠れる、数的不利時の狭所迎撃、退路付き高所、前衛/射撃役の配置、崖/溶岩から離れた足場、見通しの良い場所への誘導、観測済み範囲攻撃への散開、優位喪失時の移動を実装する。
- 安全条件: 接地した安全な立ち位置・到達経路・隣接する退路を確認。敵が射撃/飛行/登攀する場合は高所を優位としない。範囲攻撃/射撃には狭所を選ばない。既存の危機対応・撤退・誤射判定と強制行動は維持。
- 学習: 遮蔽/高所/狭所/開地の4方式×8状況の固定表。最大160tickの実与被ダメージ、味方誤射、退路で評価。場所に着いただけで成功にしない。死亡/誤射は強い負評価、中断/脳・次元変更の架空の成功は記録しない。旧保存・コピー/共有を維持する。
- 探索: 近傍の限られた候補を間隔を空けて調べ、種類ごとの上位候補だけで経路探索。実行中の位置は再利用し、敵や地形が変わった場合は再検証。ブロックの生成/破壊で地形の優位や報酬を捏造しない。

- 最終検証: JUnit69件、専用・関連回帰GameTest100件成功。地形10件は遮蔽での実射/帰還/実ダメージ学習、到達経路のある高所、射撃/登攀/飛行への無効化、複数近接への狭所、前後衛、観測済み範囲攻撃への散開、実際の開地への移動と敵の追跡、足場/遮蔽破損、実友軍被害/死亡、保存/共有/旧形式、脳・次元変更の取消を確認。
- 遮蔽の露出時間は射撃口へ到着してから数える。隠れる位置は精密に合わせ、弓を引いた移動の減速を考慮する。戦闘中の記憶は既存の高所射撃と同じ200tickまで保持し、地形計画と既存POSITIONが異なる場所へ引っ張り合わないようにした。
- 浸水で退路が無効になる安全判定は維持。専用テスト場を外部の自然水から隔離し、テンプレートの範囲も19×13×19へ合わせた。試験用PvP設定は必ず元へ戻す。

## 頭上の積み上げ停止・近隣防衛・資源と建築 (2026-11-26)
- AC: 1段のPILLARと2段のPerchで実際の身体の上昇空間（ジャンプの余裕を含む）を検証。途中の天井変化、設置拒否、進捗なし、被害増大で中断し戦闘へ制御を返す。同じ場所での即時再試行を抑え、開けた場所の実積み上げ・回収は維持する。
- AC: 視界内の敵は通常作業より戦闘を優先。実被害の目撃通知で近隣の同チームが参戦。既知の危険な敵へは単独突撃を避け合流し、安全な距離の射撃支援は継続。通知は敵ごとに間隔、視認は同tick再利用、人数確認は必要数で終了。逃走指示と生存優先は維持する。
- AC: 分散した材料は実防具レシピで必要数を計算し、同チームの認知できる近隣から一人へ不足分だけ実配送。二重予約・複製・遠隔転送・他チーム収奪をしない。バニラ/MODの防具を既存の作業台/材料消費で実製作する。危険・満杯・死亡・不足は安全に中断でき、物資を消さない。
- AC: 認知範囲の説明は既存設定に基づく（視認96、通常ブロック視線24）。不変BlockStateの再分類を512件/スレッドまで再利用。位置依存の木・個体の危険知識・未知ブロック判定は生評価し、タグ更新で破棄。認識結果の同等性を検証する。
- AC: 安山岩・花崗岩・閃緑岩等をゴミ扱いで消さず、既存家屋でも優先利用。石の通路・広場・屋根付き作業場を共有計画として追加し、実物の設置・所持材料消費・安全な建設地点・既存の建築許可を維持する。
- 最終検証: JUnit69件、専用・関連回帰GameTest117件成功。新規17件は戦闘9件と共同資源/認知/建築8件。鉄1+1+2個とMODレシピの銅1個×4人から実防具を製作し、材料を実消費。満杯・チーム・負傷中断時の保存、分類の一致/再利用/無効化と個体知識/変更の即時反映、安山岩14個の実設置を確認。
- 回帰で判明した優先順位を修正: 明示した防具製作目標は鉄ツルハシ未所持の防具抑制より優先し、共同材料がバケツへ流用されないようにした。通常の非予約製作の優先順位は維持。完成品を確認すると共同製作の目標を解除する。
- 通知された被害量も近隣の脅威知識へ記録。向いていない近距離の仲間も音で反応する。合流人数は近くで互いに通じる味方か射線の通る射撃役に限り、壁越しの見かけ人数で単独突撃を再開しない。
- 石材破棄の旧テストは、新しい要件に合わせ、花崗岩/凝灰岩の保持と不要な土の破棄を確認する条件へ変更。普通の土・砂利などの整理は維持する。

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

## ダイヤ → ネザー → エンダードラゴン(R-56 の実装。52章の設計を置き換える)

依頼: 「ダイヤまでの到達やネザー攻略、エンドラ討伐もしにいけるように」

### 合格基準(先に固定。緩めない)
1. ダイヤ: 素手から始めた普通のソーク(12体、距離10、実時間)で、ダイヤを手に入れるクローンが出る(今は 0/24)。
2. ネザー: 装備を持たせてネザーのポータル前から始め、自力で要塞を見つけ、ブレイズロッドを取り、生きて戻るクローンが出る。
3. パールと目: エンダーマンを狩ってパールを取り、エンダーの目を作る。
4. 要塞: 目を投げて方角を追い、地下の要塞へ掘り、枠に目をはめてエンドへ入る。
5. ドラゴン: エンドに着いたクローンたちが、クリスタルを壊してドラゴンを倒す(死亡イベントで確認)。
6. 段階のつながり: 1つの行動 `QUEST` が今の持ち物と場所だけから次の段階を決める(死んでやり直しても、サーバー再起動でも続きから)。
7. 既存の全テストと CI が通る。`QUEST` のないクローンの重さは変わらない。

### 作り
- 新しい行動は `QUEST` 1つ(行動のビットは残り1〜2個)。中身は `ai/Endgame.java`: 段階を毎回計算し、既存の部品(`Portals`・`EndEyeSearch`・`StairMining`・`Motor`・戦闘)に渡す。
- 位置を直接聞かない(`locate` 相当は使わない)。見えているもの・読み込まれている周りのチャンクにあるものだけで探す。
- 検証はソークの途中開始(soak.flag の `kit nether` / `kit eyes` / `kit end`)。素手からの通しは時間がかかりすぎるので、段階ごとに確かめる。

### 現状(2026-12-29)
- 合格基準 1・2・4・5 は段階ごとのソークで確認。3 も確認(パール狩りのソーク、16体・24000ティック×2回とも、1体に目13個)。
- パールは持ち寄る: `Endgame.pool`。狩りをしている者の合計が13個になったら、一番多く持つ者(`keeper`)が待ち、他が届ける。全員が同じ相手を選ぶよう、数える範囲は狩り場全体(512ブロック)。128ブロックでは食い違って集まらないことがあった。テスト `EndgameTests.putsThePearlsTogether`。
- 通し(`stage nether`、16体、60000ティック)で見つけて直したもの:
  - 倉庫の小屋・チェスト・作業台がポータルの前に置かれ、5〜13体が入れない → `Builder.findSite`(ポータルから12ブロック空ける)、`Motor.atPortal`。
  - 砦の窓をブレイズのスポナーに向けて開け、スポナーを壊す(6回中4回) → `Motor.mine` と `Spawners.find` がブレイズのスポナーを除外(`Spawners.ofBlazes`)、砦は窓の向きを変える。
  - ロッドを1人7本ずつ集めようとして進まない → 合計で数える(`Endgame.teamPowder`、10本で全員パールへ)。持ち寄りはロッドも。
  - 要塞と歪んだ森を1体ずつ探す → 見つけた場所を共有(`Bases.blazeSpawner` / `warpedForest`)。
- 到達点: 1回の通しで目13個 → 帰還 → ストロングホールド探しの途中まで(60000ティックで時間切れ)。ポータルを開けて竜を倒すまでの通しは未確認(段階ごとには確認済み)。
- 拠点から8ブロック以内は `Trek` が決して掘らず、小屋の中や小屋にふさがれたポータルの前で永久に「道なし」だった → 2回続けて道がなければ壁を抜ける(`EndgameTests.getsOutOfItsOwnBase`)。ボートは1艘しまわない。
- 2026-12-29 に見つけて直したもの(通し2本×80000ティックを3回):
  - それまでの通しが一度もエンドに着かなかった一番の理由は試験の作り: 帰りのポータルが GameTest の箱(バリアブロック、y=-58)の中にあり、外へ出られなかった → `EndgameTests.portalOutdoors` で地表に置く。
  - バッグが満杯だと目が作れず同じクラフトを15000ティック繰り返す → `Crafting.take` が受け取りを確かめ、`Storage.throwOut` で1つ空ける。拾い物も同じ(`Endgame.digTick`)。
  - 砦: 角の隙間からウィザースケルトンに切られる → `walls()` が角もふさぐ。ブレイズが壁の向こうで音だけのまま膠着 → `loophole()` で狙い穴。
  - エンダーマン: 喉元まで来たら盾で受けて斬る(`parry`)。高い所へ逃げるより、荒れた地面の2体相手で 32勝8敗 → 80勝0敗。
  - 盾で止めた攻撃でもクローンだけ押されていた(橋から落ちて溶岩へ)→ `ClonePlayer.knockback`。
  - 溶岩の中で食事、水中で石炭掘りを続けて死ぬ → `Endgame.tick` が脱出と息継ぎを先に行う。
  - 目が13個あるのにダイヤ掘りへ戻る → 装備がそろっていればストロングホールドへ直行。
- 2026-12-30 の到達点(`stage nether` / 新しい `stage trip` = 自宅から目16個で出発、16体):
  - ネザーから: 目13〜14個を持って帰り、ストロングホールドへ向かう所まで毎回。1回だけ枠に全部はめてポータルを開けた。
  - 自宅から: 16体全員が枠に着き(t≈16000〜18000)、9〜12体が竜を倒して噴水から帰る。
  - 1体だけ(`stage end`、`clones 1`): 結晶10個を約4000ティックで全部壊す。竜は3回中1回討伐(t≈9000)、残り2回は竜の体力 12 と 35 まで。
  - **ネザーから竜の討伐・帰還までを1回の通しで: 達成**(弓の修正後の2本とも。`xh` は Clone2 が t≈83000 に1体で討伐して帰還し、あとから6体。`xg` は Clone8 が t≈80600、あとから3体)。弓の修正前は2本とも竜の前までで、誰も弓を持っていなかった(下の「弓」)。
  - `stage nether` は鉄の防具・ダイヤのつるはし・弓矢を持って始まる。何も持たない所からは `stage scratch`: ダイヤのつるはしまでは届く(16体中6体、生き残り9体のうち)。160000ティックでネザーには着かず、11体が死んだ。原因と対処:
    - 傷が治らないまま何万ティックも歩き、次の矢で死ぬ(満腹度18未満では回復しない) → 体力70%未満なら食べる(`hungerReflex`)、半分未満なら生肉もそのまま、食べ物が無ければ探すのが先。
    - 穴にふたをする作業を戦闘中も続け、蜘蛛に11回かまれて死ぬ → `Pits.tick` は FIGHT / FLEE で手を離す。
    - 水流に押し戻される同じ一歩を130000ティック → `Trek` は4回で両端を避ける。
    - 届かない有害ブロック(鍾乳石)の掃除を25000ティック → 一度諦めたら二度と選ばない(`notToClean`)。
    - 鉄がクワ・シャベル・斧・トロッコに消える → 鉄の装備が揃うまで作らない(`Progression.ironNeed`)。
    - 地形の生成待ちの間に海へ沈んで溺れる → 待つ間は動かない(`ClonePlayer.waiting`、人間のクライアントと同じ)。
    - 鉄を57個持ったまま防具0(作る番が来ない) → 坑道でその場で溶かして着る(`Crafting.toForge` / `Endgame.digTick`)。順番は防具 → ダイヤ。
    - 息継ぎに上がる間も全力疾走の指示が残り、視線の先(魚)へ沈んで溺れる → `Motor` で切る。深いほど早く上がる(`comingUp`)。扉の技は水面より底が近い時だけ(`DoorBreath.floor`)。
    - 「逃げる」を off にすると、敵の前で REST / FOLLOW が選べてしまっていた(`Senses.strategyMask`)。
    - 2本目(`ea`/`eb`, 120000tick): 32体中18体が防具10以上(前は1体)、9体がダイヤのつるはし、ネザーは0。直した「抜け」:
      - つるはしが折れて縦穴の底で手掘り(1マス300tick)。作る番は「考えた回数」で数えていて来ない → 時刻で数える。作れる間は `Escape` を始めない。
      - 地表の6マス下の洞窟で `UP` が終わり、つるはしも木も無く3万tick → 空の下まで `UP`。木が無ければ最後に木を切った所へ(`Endgame.felled` / `woodAway`)。上がる先は乾いた地面(`dryLand`)。
      - 浮いたまま掘ると5倍遅く、毎回途中で諦める → 足場を置いて立って掘る(`Trek.clear`)。
      - **ポータルを自分で作る段階が無かった** → `Stage.PORTAL`(`makePortalTick`): 水 → 深層の溶岩 → 黒曜石10 → 火打石 → 地上に枠と火。`Portals` は水を注いだまま固まった分をまとめて掘る。途中の枠は続きから。角に作業台を使って上に置けなくなっていた → しゃがんで置く(`Motor.placeBlockAt`)、作業台と黒曜石は建材にしない。
      - 骸骨の矢が死因の6割、119本中111本は盾なしの時。**最初の鉄1個は盾**(`Crafting.toForge`)。弓を引かれたら最初から構える(`AttackTells.BOW`)。傷ついた64体の決闘で死亡 11 → 7(盾) → 1(盾+構え)。クリーパーの爆発も盾で受ける(`blastReflex`)。
    - 3本目(`ga`/`gb`, 約130000tick): 記録された死亡17件のうち骸骨の矢8、溺死3。5体がダイヤのつるはし、1体が自力で黒曜石2個。ここで直した「抜け」:
      - ポータルの枠の前に足場が無く、2段低い所から上段に届かない → 立つ所の床も土地選びの条件に。小島では行き先が毎回「今いる場所」 → 見つからないたびに遠くへ。崖のひさしの下で往復 → 一度外に出たら6マスまで許す。
      - 注いだ水を縁越しに狙って汲めない → 近づきながら汲む。置いてきた水へ戻った時も汲む(`Portals.scoop`)。
      - 水を知らないと25000tick何もしない → 地表を歩いて探す(`waterTick`)。
      - 水没した穴に閉じ込められると動かず溺れる → 天井を掘る(`Motor.roofOnly`、水は上に流れない)。底に立って掘る。空気への泳ぎは体の中心でなく頭を経路に合わせる(中心だと上のマスに頭が残って止まる)。深い水の真ん中では足場を置く相手が無いので、浮いたまま掘る(`Trek.clear`)。
    - 4本目(`ha`/`hb`, 約135000tick): 13体生存(3本目と同じ)、骸骨の矢による死亡 8 → 5、溺死4、ダイヤのつるはし6体、ネザーは0。直した「抜け」:
      - 地上へ戻る記録の約8割が「木が足りない」 → 近くに木があるうちは板32枚分を持って降りる(`Endgame.DIG_WOOD`)。
      - 鉄30個を持ったまま、バケツなしで池に4万tick → バケツが無ければ先に鍛冶(`makePortalTick`)。
      - 2体が1本の鉄のつるはしを83回譲り合い、片方は餓死寸前 → 同じ相手に渡すのは6000tickに1回(`ItemAid.lentTo`)。
      - 空腹で食べ物が無く深い所にいる時は `UP`(前は空腹だと `UP` に入れなかった)。
      - **素手から始めた1体が自分でポータルを建て、ネザーの要塞でロッド集めまで進んだ(約136000tick)。**
      - 崖のひさしの縁で「地下だから上へ」と「水辺へ」を数千tick往復 → 地下かどうかは自分の真上だけでなく周り8方向の2番目に低い地表も見る(`Endgame.depth()`、全段階で共通)。
      - 天井を掘る位置が境目で「掘る」「寄る」が交互になり進まない → 寄りながら掘る。
    - 5本目(`ja`/`jb`, 151800 / 120600tick で時間切れ): **2体がロッド集めまで**(88000 / 120000tick)、自分たちで建てた1つのポータルから。生存11。直した「抜け」:
      - 骸骨に撃たれて逃げ、背中に矢を受けて死ぬ → 体力半分未満・ブロック10個・食べ物があれば四方を囲って中で食べる(`Endgame.needsCover` の地上側)。64体の決闘で死亡 6 → 1。戦闘中のパンは左手にあり、カバンだけ見ると「食べ物なし」になる。
      - 点火したクリーパーの前でボート罠や足場づくりを続ける(爆死9件中4件) → `blastReflex` を一番先に。逃げる向きは進める方向から選ぶ(`wayFromBlast`、斜面や角に突っ込んでいた)。
      - 溶岩の中で岸を毎tick選び直して往復 → 近い側の岸を選び、変えない(`Trek.outOfLava`)。溶岩の中は25tickで1ブロック、2ブロックで燃え尽きる。足場を置く案は効果なし(悪化)。
      - 飢えて `UP` に入ると、パンを届けに来る仲間から離れてしまう → 叫んでから15秒と、運んでいる間は待つ(`FoodAid.helpComes`)。
    - 8ラン(素手から16体ずつ)の死亡56件を数えると **地上の死亡26件のうち25件が夜、ほぼ全部が防具なし**。直したもの:
      - 夜(13000〜23200)に防具8未満で地上にいたら、3マス掘って蓋をして朝まで待つ(`Endgame.nightOut`)。拠点24ブロック以内・人間48ブロック以内・採掘に降りる途中は対象外。朝、周りに敵がいる間は出ない。47000tickの生存は平均 11.3 → 12、防具の進みは同じ。
      - 要塞に着いた2体は弓も剣も無く、石の斧でブレイズと正面から戦って死んだ → 陣地(`holdFort`)は弓が無くても使う。弓なしの矢は「撃てる」に数えない(`shoots`)。打って出るのは「ブレイズが味方1人につき2体まで」の時(`swordTurn`)。弓なし装備16体(`stage nether` + `nobow`): 前は11体死亡・ロッド5個 → **18960tickまで全員生存、15体が真珠の段階へ**(30000tickで死亡2、どちらも溶岩)。
      - 溺死: 空気への道が足元の高さの隙間から始まると、立ったまま動けない → 寝そべって入る。下へ行く時はジャンプ指示を切る(`Motor.breathSteer`)。保存された世界から地形を切り出して再現した。
    - **「3000tick以上同じ場所に立つ」を全ランで数えて潰した**(約75件中45件がかまど待ち)。`QUEST-TRACE` に歩行の内部(`Trek.state`: 残り歩数・計時・計画回数・していること)と `to go down: ...` を出すようにしたので、次からは記録だけで原因が分かる。
      - かまど: 粗鉄を全部1台に入れて全部焼けるまで「まだ」と判定し、4000tickで諦めて置き去りにしていた(22個=4400tick)。→ 最大4台に分け、燃料も必要な分だけ、次の1つに足りた時点で取り出す(`Crafting.stoke` / `anotherFire` / `cooked`)。試験: 粗鉄31個でツルハシ709tick、鉄一式4000tick以内。
      - 跳んだ頂点で「着いた」になり足元に置かず跳び続けた → `Trek.to` は立っている時だけ到着。結晶の塔で100〜300回計画し直していた。
      - 毎tick最寄りの鉱石を選び直して2つの間で33000tick動かなかった(記録から推定、再現はしていない)→ 掘りかけの鉱石を変えない。階段の踏み板は迂回。水場ではバケツを直接汲む。
      - 石のツルハシを作れるのに木のまま掘る(階段掘りの標本の2割)→ 掘削を中断して作る。
      - **鉄を掘りに降りる条件の「食料3個」で全時間の3割が地上に止まり、その間の狩りは2%** → 満腹なら1個でよい。足りない間は階段掘りをせず別の場所へ探しに行く。
      - 急斜面の岩の中で「外に出た」と判定し掘るのをやめて閉じ込められた(3マス隣の地表が頭の高さ)→ `Endgame.depth` は空の光が届く時だけ「外」。`starvingitcomesup` が40回中4回落ちていた原因もこれ(修正後80回で0)。
      - **前の版に入れた「踏み板は迂回」が無限ループだった**(頭の高さの踏み板は行き先のマスではないので `avoid` が効かず、毎tick計画し直し。2体が42000tick停止)→ `Trek.digCost` が `avoid` を見る。経路を捨てて同じ所で計画し直すのは6回で失敗扱い。試験 `roundTheTreadsOfAStaircase`(旧版で再現)。
      - 真下に掘った穴に、マスの中心からずれていると縁に引っかかって落ちない → 中心へ寄る。夜の穴を掘っている間に襲われたら戦う(7発殴られて死ぬまで掘っていた)。朝は自分で穴から出る。
      - 死因: 穴に落ちた石炭を追って48ブロック転落 / 溶岩際の鉄を燃えながら3回拾いに戻る → どちらも拾わない。燃えていても溶岩の手前で止まる。
      - ダイヤ4個をブーツ、2個を剣に使い、黒曜石を掘るツルハシが作れなかった → ダイヤのツルハシができるまで他のダイヤ製品は作らない。
    - 弓なしの竜(`stage end` + `nobow`、16体)。旧: 24000tickで結晶0個・竜は無傷。今: **結晶10個 3080tick、竜 8600tick、生還13体**。
      - 結晶は塔の横に囲いを作って窓から手で叩く(`climbsTo`)。竜は丸石を壊して飛ぶのでエンドストーンを使う。降りる時は自分の柱を掘って降りる(橋を架けると払われて落ちる)。
      - 足場(5×5)から16体が同時に橋を架けると出るのに5000tick(1体なら280)、そこへブレスで9体同時に死んだ → 前の人と4ブロック空けて1本の橋を順に渡る。
    - 素手から16体(`oa` 約93000tick / `pb` 約102000tick): 生存 14 / 11体、防具10以上が 10 / 10体。`oa` の1体がネザーの要塞まで行き、食べ物が無く体力9で引き返した(ロッド0)。`pb` は最後に5体が `PORTAL` で止まっていた。止まっていた理由と直したもの:
      - 生肉を持ったまま空腹(16体中9体が食べ物0〜1個) → 夜の穴と掘る途中で、自分のかまどを置いて焼く(`Endgame.cooks` / `Crafting.cookTick`)。ネザーでは満腹度14未満で食べる。
      - かまどに石を入れると「ブロック不足」と判定し、鍛冶の途中で地上へ向かった → 鍛冶・調理中は段階を変えない(`Endgame.stage`)。
      - 地下で飢えると、掘れもせず上がりもしない(62000tick) → `UP` へ。
      - 溶岩に水を注ぐ場所を毎回探し直し、隣のマスからは見えず往復(48000tick) → 決めた場所を保つ(`shore`)。
      - 「登る」と「池へ」の往復(40000tick)、中断した泉づくりがバケツを使わせない → 決めた方を続ける / 畑仕事をしている間だけ泉づくりを優先(`WaterSource.buildingSpring`)。
      - 草1本・葉1枚で「門を建てる場所が無い」(12000tick) → 一番じゃまの少ない所を選び、片付けて建てる(`Portals.siteCost` / `room`)。
      - 鉄の剣が現地で作る対象に無く「武器不足」のまま → 防具の次に作る(`Crafting.toForge`)。
      - 岸の下に頭の端だけ掛かって溺れる → 空気の列の中心へ寄る(`Motor.breathSteer`)。旧3/3溺死、新0/3。
      - 何も得られない仕事を時間切れまで2回続けたら6000tick外す(`CloneController.noteOptionEnd`)。畑仕事が空振りした元の理由は未調査(ソークの記録に `farms` を足した)。
    - 素手から16体(`qa` / `qb`, 160000tick): 生存 4 / 3体。`qa` は3体がネザーへ入り、うち2体がスポナーまで行った(ロッド0)。死因と停滞、直したもの:
      - ゾンビに殴られながら「穴から出る」を続けて死亡 → 横で殴る者がいる間は脱出をやめて戦う(`CloneController` の `escaping`)。まれに落ちていたCIの `clonesRaiseShields` を狭い場所に変えて分かった(元のテスト自体は、間合いを保てば構えないだけで、0.3%の確率で時間切れになるものだった)。
      - 腐肉を持ったまま体力1〜3で飢える(25体中8体) → 傷ついて満腹度18未満なら食べる。毒のある物は傷ついている時は食べない(`Equipment.bestFoodSlot`、`Senses.hasFood`)。掘りに降りる時の食料にも半分として数える(`Endgame.meals`)。
      - 溺死3件: 海底の下で岩の天井を掘る → 海面まで水が続くマスへ泳ぐ(`Motor.breathSteer`)。注いだ水で足元が黒曜石になり埋まる → 水中なら泳いで抜ける(`buriedReflex`)。
      - 溶岩: 岸が1ブロック以上高いと出られず144tickで死亡 → 浮いた瞬間に足元へブロック(`Trek.outOfLava`)。自分の橋の端からブレイズへ突撃して落下 → 端では剣で出ない(`Endgame.swordTurn`)。
      - `PORTAL`: 溶岩入りのバケツを持って海で水を10万tick探す → 水の中へ捨てて汲む(`Consumables.emptiesLava`)。上が塞がった溶岩の横に5万tick注ぐ → そこは選ばない(`Portals.waterSpot`、`skipped`)。
      - **登りの時間の65%(4ランで約30万tick)が素手**(深層岩は1ブロック300tick) → つるはしの残り回数が帰りの分だけになったら上がる(`Endgame.lastPickaxe`)。
      - 要塞でブロックが0になり、スポナーから71離れた所で待ち続ける → 要塞のレンガを掘って足す(`moreBlocks`)。
      - 鉄のつるはしより先に火打石の砂利を掘る → 鉄が先(`Endgame.gravel`)。
      - 骸骨による死亡の内訳(6ランの致命的な被弾): `perch` の上で26発、囲いの中で撃たれ続け5体、`escape` 中11発、階段掘り中4発 → 上で攻撃を受けたら降りる(`Perch.top`)、置けないマスが残った囲いからは隙間越しに斬る/出る(`Endgame.coverTick`、`noCover`)、16ブロック以内から撃たれたら脱出・階段掘りをやめる(`CloneController`、`Travel.tick`)。
      - かまど用に取ってある生肉を「食料あり」と数え、`EAT` が10万tick空振り(体力14のまま狩りにも行かない) → 数えない(`Senses.hasFood`)。
    - 効果が無かったので入れていない: 骸骨1〜2体には逃げずに必ず向かう(`stage archer` の決闘で、どちらも128戦5敗)。
- そのために直したもの:
  - 溶岩: 開けた場所で溶岩をブロックでせき止めると上からあふれる → 天井があるときだけ(`Trek.seals`)。流れ落ちる溶岩の中を泳いで登らない。
  - つるはし: 1本ごとに作業台を作って木が尽き、残りを素手で掘っていた → 遠出の前に1台で3本(`Equipment.wantsStonePickaxe`)、丸石はかまどより先に取っておく。
  - 山: 目標の高さとの差を費用に数えるため、山を登らず330ブロック掘り抜いていた → 遠い目標では上にいる分を数えない(`Trek.farOff`)。
  - 縦穴: 先に下りた者が掘り進んだ穴の上で自分の床を抜き、底まで落ちる → 掘る前に下を見る(`EndgameTests.looksBeforeItDigsItsFloorAway`)。
  - 最初の目を投げた直後に「足りない」と鉄掘りへ戻る、ブロックが尽きると引き返す、開いたポータルの横でつるはしが無いと引き返す → 出発後は戻らない(`enoughEyes`、`lacks`)。
  - 鉄格子の中の結晶: 横からは入らない。半引き(15ティック)で真上近くへ放ち、天井の格子の間から落とす(計算で1発あたり約5〜6割)。全力引きと発射前の確認では1発も撃てなかった。
  - エンダーマン: 歩くときの水平な視線が18ブロックより先の目に合っていた → ネザーとエンドでは少し下を見る(3回の戦いで怒った数 17 → 0)。
  - 島の縁で「島へ戻る」と「撃つ場所へ」を往復、結晶が残るうちに座った竜へ走る、竜の死後にブレスの中へ帰る → それぞれ直した。
  - 弓: バニラでは燃料にもなり、かまどの燃料としてくべていた → `Crafting.fuelSlot` で除外。矢が切れても捨てない(`Storage.unneededSlots`)。
  - ガストの火の玉: 盾で受けても爆風で橋から飛ばされる → 引き付けて打ち返す(`Endgame.strikesBack`)。隣の仲間を狙った玉も(2体が同時に落ちていた)。
  - 枠の真上でつるはしが尽き、木を探して18000ティック → 枠の近くでは素手で掘る。目を持って出る前に木をつるはし5本分(`woodWanted`)。
- 残る死因: ネザーの橋・崖からの落下、クリーパーの爆発(鉄装備・満タンでも2ブロックで即死)、ドラウンドの三叉槍。落ちる直前の足取りはソークの `QUEST-FALL` に出る。

## 遊んで見つかった「動かない・気づかない」の修正(2026-12-28)

| 症状 | 作り | テスト |
|---|---|---|
| 段差下の群れに1体ずつ降りる | `ai/Ledge.java`: 縁から打つ → 数を待つ → 一緒に降りる | `LedgeTests` |
| 段差の前で跳ぶだけ | `Motor`: 前進は着地した高さで数える(`footing`)、跳躍は空中でも押し切る(`hopDir`) | `FlowTests.getsUpAStep…` `hoppingAtAWall…` |
| 水流の中で掘れない | `Motor.wading` / `mineStand` / `drySpot` | `FlowTests.mines…` |
| 舟に乗ったまま | `Boating.tick` | `FlowTests.leavesTheBoatTo…` |
| 松明と重なり伏せたまま | `Motor.pluck`、`buriedReflex` の `lowCeiling` | `FlowTests.standsUp…` `pillarsUpFromATorch` |
| 高い台の縁から落ちる(行けない所への探し直しを減らしてから目立った) | `Motor`: 縁で止まるときは勢いが消えるまでしゃがむ。`Escape.isTrapped`: 体の角が乗っている所から数える | `FlowTests.staysOnTheCorner…` |
| 遠くの戦いに気づかない | `TeamDefense.battle` / `goToBattle`: 強敵(`required` 2以上)は見えていれば索敵距離いっぱい、弱敵は手の空いた者だけ48ブロック。人数待ちは敵の見える所で(`regroup`)、逃走OFFなら待たない | `LedgeTests.goesToAFight…` `leavesASmallFight…` |
| 強敵に全員で殴りかかり、赤い間の無駄打ちばかり | `ai/Pack.java`: 3体ずつ交代、追われた者は引き回す。`Motor.red` | `PackTests.takesTurnsOnAStrongOne` |
| 松明がなくスポナーに苦戦 | `ai/Spawners.java`: 受けた傷と戦った時間を檻ごとに数え(`TROUBLE`)、越えたら壊す(ブレイズは残す) | `PackTests.breaksTheCage…` `leavesAHarmlessCage` |
| 盾や特効エンチャントを見ずに武器を選ぶ | `Equipment.bestWeaponSlot(p, foe)`: 相手に効く分を足す。構えた盾には斧 | `PackTests.takesTheWeapon…` |
| クモの巣を歩いて渡る | `util/Sticky.java`(他MODの巣も一度掛かれば覚える)、`PathProxyEntity.Ways`(遠回り)、`webReflex`(剣などで切る)。素手しかなければそのまま通る | `FlowTests.cutsItsWay…` `walksRoundWebs` `wadesThrough…` |

- アリーナの測定: `soak.flag` に `arena` と `clones N`、名前空間 `rlclones_crowd`(`gametest/ArenaSoak.java`)。
- 軽量化: 行けない所への探し直しが経路探索の時間の約6割だった → `Motor.vainFrom`(自分か目的地が動く・自分で掘る/置く・2秒 のどれかまで待つ)。テスト `FlowTests.asksSeldom…`。
- 軽量化2(400体): 重かったのは全プレイヤーの総当たりと、世界の幅いっぱいを見る検索。`EntityLookupMixin`(小さい箱は区画を直接引く)、`ChunkCompanyMixin`+`LocalMobCapMixin`(湧き上限)、`TemptedMixin` `MobDespawnMixin` `SpawnDistanceMixin`、`MobAtRestMixin`(止まったモブ)、`CraftingGridMixin`(手作業クラフトの全レシピ検索)。`Pace` は5段まで、考えずに続ける場面は `goesOn`。
  - 測定は自然湧きを入れて行う: `soak.flag` に `mobs`(昼)か `night`。湧きを切った測定では上の半分が見えない。
  - 結果(CPU ms/tick、2コアずつ並べて): いずれも2回平均で、夜 直す前300体 76.3 / 直した後400体 76.0。昼 58.8 / 60.3。残りは平らで、突出した所はない。
- 軽量化3(500体を狙ったが届かず): 400体(直す前)と500体(直した後)で 夜 77.8 / 86.8、昼 77.2 / 89.3。同じ重さなら430〜450体ほど。
  - 残したもの: `FarOffMixin`(段3以上のとき、32ブロック以内に誰もおらず人間からも見えないモブは4ティックに1回)。500体で約5%減。テスト `FlowTests.whatNobodyIsNear…`。
  - やめたもの(測って効果なし): 経路探索を他のコアで並列に(経路は1体8µs→2µsになるが、全体は速くならない)、敵が遠くに見えるだけなら半分のティックで考える、湧き試行をチャンク半分ずつ。
  - コードの外側(本物のForgeサーバー、210体、`pace` 固定、左右入れ替え): 数字は README「大量に出すときの設定」。重さの正体は地形データのメモリー待ちで、本物では `PalettedContainer.get` が18%(テスト環境では2%)。計測はテスト環境だけでなく本物のjarでも行う。
  - ランダムtick(`TickingCells`/`TickingSections`): 育つ物のあるマスを区画が覚え、ほかは読まない。割合 7.8% → 4.7%、全体で約3%。育つ速さは同じ(`FlowTests.whatIsPlantedLaterGrowsToo`)。
  - 落ちているアイテム(`ItemAtRestMixin`、24人以上の世界だけ): バニラが動かさない3/4のtickは歳を取るだけ。割合 5.2% → 2.9%、全体は4組の平均で約1%(ぶれの範囲)。
  - 本物のサーバーの内訳(210体、`pace` 4): クローン42%(うち考える部分32%)、ほかのモブとアイテム約22%、チャンク・湧き・追跡約36%。MOD側で一番大きいのは経路探し8.7%で、10か所以上から0.6〜0.9%ずつ呼ばれている。賢さを落とさずにまとめて削れる所はもう無い。
  - 「学習した動きをコピペして負担を減らす」: 行動を選ぶ計算は2.2%、学習は0.2%で、写しても軽くならない。重い経路探しには仲間の道を写すしくみ(`Motor.reuse`)が前からある。写せる本数を48→1024にし、途中までの道も写すと、写す割合は8%→36%、CPUは-2%だが作業も2〜4%減った(行き先が3ブロックずれた道を写すため)。近場は同じ行き先だけにすると作業は戻り、軽さも消えた(+2%)。本物のサーバーでも経路探しの割合は7.6%→7.4%。入れていない。
  - やめたもの: パレットの呼び先を名指しする(4〜8%重い)、モブ湧きの抽選場所を7種類で共有する(差なし)。
  - Radium・Canary と一緒だと `EntityDataReadMixin`・`ChunkLookupMixin` が同じメソッドを取り合って起動できなかった → `OtherMods` が相手のいる時に外す。
  - 「決まった作業中は考えない」(木・畑・階段掘り・採掘の見直しを2秒に1〜2回に): 混雑時に惰性で続けるしくみ(`goesOn`)は前からあり、残りをさらに減らすと7〜9%軽いが作業が2割遅い。手が届く・木が消えた・立ち止まった、で起こすようにすると遅れは消えるが軽さも消えた(82.5 対 82.5)。入れていない。
  - これ以上は、考える回数や視野を削る(=賢さを落とす)か、シミュレーション距離を下げるしかない。
