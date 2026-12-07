package com.gangho.yujeon

import android.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

const val GROUND = 290f      // 지면 y (논리 좌표, 화면 높이 360 기준)
const val ROOM_W = 1700f     // 방 길이

class FloatText(var x: Float, var y: Float, val text: String, val color: Int, var life: Float = 0.8f)

class Fx(val x: Float, val y: Float, val w: Float, val h: Float, var life: Float, val color: Int)

class Proj(
    var x: Float, var z: Float, val vx: Float, val dmg: Float,
    val fromPlayer: Boolean, var life: Float, val stun: Float = 0f
)

enum class EType(
    val label: String, val w: Float, val h: Float, val speed: Float,
    val hp: Float, val dmg: Float, val range: Float, val windup: Float, val recover: Float
) {
    GRUNT("요괴", 34f, 50f, 70f, 60f, 10f, 48f, 0.55f, 0.8f),
    ELITE("정예 요괴", 44f, 66f, 85f, 220f, 18f, 60f, 0.45f, 0.7f),
    BOSS("흑풍 괴수", 78f, 110f, 70f, 900f, 26f, 100f, 0.8f, 0.8f)
}

enum class EState { CHASE, WINDUP, ATTACK, RECOVER }

class Enemy(val type: EType, var x: Float, hpMul: Float, val dmgMul: Float) {
    val maxHp = type.hp * hpMul
    var hp = maxHp
    var facing = -1
    var state = EState.CHASE
    var timer = 0f
    var stagger = 0f
    var bleedT = 0f
    var pattern = 0          // 보스: 0 내려찍기 / 1 돌진 / 2 탄막
    var hitDone = false
    var credited = false     // 완벽 회피 보상 중복 방지
    var idle = 0f
    var flash = 0f
    var phase2 = false
    val alive get() = hp > 0f
}

class Player(val kit: SchoolKit, maxHp0: Float) {
    var x = 120f; var z = 0f; var vz = 0f; var face = 1
    var maxHp = maxHp0; var hp = maxHp0
    val maxNe = 100f; var ne = 100f      // 내공
    val maxSt = 100f; var st = 100f      // 기력
    var qi = 0f                          // 기세 (100이면 필살)
    var invuln = 0f
    var dodgeT = 0f; var dodgeDir = 1
    var act = 0f                         // 행동 잠금
    var pending: Skill? = null; var pendingT = 0f; var pMult = 1f; var pStun = 0f
    var combo = 0; var comboT = 0f
    val cd = FloatArray(3)
    var blocking = false; var blockT = 0f
    var stunned = 0f
    var talisman = 0f                    // 귀환부 시전 남은 시간
    var atkBuff = 0f                     // 게이트 내 임시 공격 보너스
    val alive get() = hp > 0f
}

enum class RoomType(val label: String, val desc: String) {
    NORMAL("일반 전투 구역", "표준 위험 / 표준 보상"),
    ELITE("정예 전투 구역", "높은 위험 / 희귀 마석·비급 조각"),
    REST("휴식 구역", "체력·내공 일부 회복"),
    EVENT("기연 구역", "무작위 사건 (이득 또는 함정)"),
    BOSS("보스 구역", "게이트 수호자")
}

/** 방 하나의 실시간 전투를 담당 (기획서 14·15장) */
class Combat(
    val grade: GateGrade, val room: RoomType, val player: Player,
    private val baseAtk: Float, ambush: Boolean = false
) {
    val enemies = mutableListOf<Enemy>()
    val projs = mutableListOf<Proj>()
    val texts = mutableListOf<FloatText>()
    val fx = mutableListOf<Fx>()
    var maseok = 0f; var scrolls = 0
    var cleared = false; var dead = false; var escaped = false
    var time = 0f
    private val rnd = Random(System.nanoTime())

    private val atkMul get() = baseAtk + player.atkBuff

    init {
        fun spawn(t: EType, n: Int) {
            repeat(n) {
                val x = 520f + rnd.nextFloat() * (ROOM_W - 700f)
                enemies.add(Enemy(t, x, grade.hpMul, grade.dmgMul))
            }
        }
        when {
            room == RoomType.BOSS -> enemies.add(Enemy(EType.BOSS, ROOM_W - 300f, grade.hpMul, grade.dmgMul))
            room == RoomType.ELITE || ambush -> { spawn(EType.ELITE, 1); spawn(EType.GRUNT, 2) }
            room == RoomType.NORMAL -> spawn(EType.GRUNT, 3 + rnd.nextInt(2))
            else -> {}
        }
        if (enemies.isEmpty()) cleared = true
    }

    // ---------- 입력 ----------
    private fun canAct() = player.alive && player.act <= 0f && player.stunned <= 0f &&
        player.dodgeT <= 0f && player.talisman <= 0f && !escaped && !dead

    fun pressJump() {
        val p = player
        if (canAct() && p.z <= 0f && !p.blocking) p.vz = 360f
    }

    fun pressAttack() {
        if (!canAct()) return
        val p = player
        p.combo = p.combo % 3 + 1
        p.comboT = 0.7f
        val fin = p.combo == 3
        val extraStun = if (fin && p.kit.school == School.FIST) 0.8f else 0f
        start(p.kit.basic, if (fin) 1.5f else 1f, extraStun)
    }

    fun pressSkill(i: Int) {
        if (!canAct()) return
        val p = player
        val s = if (i == 1) p.kit.skill1 else p.kit.skill2
        if (p.cd[i] > 0f || p.ne < s.cost) return
        p.ne -= s.cost; p.cd[i] = s.cooldown
        start(s, 1f, 0f)
    }

    fun pressUltimate() {
        val p = player
        if (!canAct() || p.qi < 100f) return
        p.qi = 0f
        val s = p.kit.ultimate
        p.invuln = s.windup + s.recovery * 0.5f
        start(s, 1f, 0f)
    }

    fun pressDodge() {
        val p = player
        if (!canAct() || p.st < 25f || p.z > 0f) return
        p.st -= 25f; p.dodgeT = 0.26f; p.invuln = 0.3f; p.dodgeDir = p.face
    }

    fun pressTalisman() {
        val p = player
        if (!p.alive || p.talisman > 0f || escaped || p.stunned > 0f) return
        p.talisman = 1.8f; p.act = 1.8f; p.blocking = false
        float(p.x, "귀환부 발동…", Color.rgb(255, 230, 120))
    }

    private fun start(s: Skill, mult: Float, stun: Float) {
        val p = player
        p.act = s.windup + s.recovery
        p.pending = s; p.pendingT = s.windup; p.pMult = mult; p.pStun = stun
    }

    // ---------- 갱신 ----------
    fun update(dt: Float, moveDir: Int, blockHeld: Boolean) {
        time += dt
        val p = player
        p.invuln = max(0f, p.invuln - dt)
        p.act = max(0f, p.act - dt)
        p.stunned = max(0f, p.stunned - dt)
        for (i in 0..2) p.cd[i] = max(0f, p.cd[i] - dt)
        p.comboT -= dt; if (p.comboT <= 0f) p.combo = 0

        // 자원 회복
        p.st = min(p.maxSt, p.st + (if (p.blocking) 3f else 24f) * dt)
        p.ne = min(p.maxNe, p.ne + 4f * dt)

        // 귀환부
        if (p.talisman > 0f) {
            p.talisman -= dt
            if (p.talisman <= 0f) { escaped = true; return }
        }

        // 이동 / 회피
        if (p.dodgeT > 0f) {
            p.dodgeT -= dt
            p.x += p.dodgeDir * 520f * dt
        } else if (canAct()) {
            p.blocking = blockHeld && p.z <= 0f && p.st > 0f
            if (moveDir != 0) p.face = moveDir
            if (!p.blocking) p.x += moveDir * 190f * dt
        } else {
            p.blocking = false
        }
        if (p.blocking) p.blockT += dt else p.blockT = 0f
        p.x = p.x.coerceIn(10f, ROOM_W - 10f)

        // 점프
        if (p.z > 0f || p.vz > 0f) {
            p.vz -= 900f * dt; p.z += p.vz * dt
            if (p.z <= 0f) { p.z = 0f; p.vz = 0f }
        }

        // 무공 효과 발동
        val pend = p.pending
        if (pend != null) {
            p.pendingT -= dt
            if (p.pendingT <= 0f) { p.pending = null; apply(pend) }
        }

        updateEnemies(dt)
        updateProjs(dt)

        val fi = fx.iterator()
        while (fi.hasNext()) { val f = fi.next(); f.life -= dt; if (f.life <= 0f) fi.remove() }
        val ti = texts.iterator()
        while (ti.hasNext()) { val t = ti.next(); t.life -= dt; t.y -= 30f * dt; if (t.life <= 0f) ti.remove() }

        if (!cleared && enemies.none { it.alive }) cleared = true
    }

    private fun apply(s: Skill) {
        val p = player
        val dmg = s.dmg * atkMul * p.pMult
        val stun = s.stun + p.pStun
        when (s.kind) {
            SkillKind.MELEE -> hit(p.x + p.face * s.range * 0.5f, s.range * 0.5f, dmg, stun, s.bleed)
            SkillKind.AOE -> hit(p.x, s.range, dmg, stun, s.bleed)
            SkillKind.DASH -> {
                val old = p.x
                p.x = (p.x + p.face * s.range).coerceIn(10f, ROOM_W - 10f)
                hit((old + p.x) / 2f, abs(p.x - old) / 2f + 12f, dmg, stun, s.bleed)
                p.invuln = max(p.invuln, 0.25f)
            }
            SkillKind.PROJECTILE ->
                projs.add(Proj(p.x + p.face * 20f, 22f, p.face * 520f, dmg, true, s.range / 520f, stun))
        }
    }

    private fun hit(cx: Float, half: Float, dmg: Float, stun: Float, bleed: Float) {
        fx.add(Fx(cx - half, GROUND - 62f - player.z, half * 2f, 46f, 0.14f, Color.argb(150, 255, 255, 255)))
        for (e in enemies) {
            if (!e.alive) continue
            if (abs(e.x - cx) <= half + e.type.w / 2f && player.z < e.type.h) damageEnemy(e, dmg, stun, bleed)
        }
    }

    private fun damageEnemy(e: Enemy, dmg: Float, stun: Float, bleed: Float) {
        e.hp -= dmg; e.flash = 0.12f
        player.qi = min(100f, player.qi + 6f)
        float(e.x, dmg.toInt().toString(), Color.WHITE, e.type.h)
        if (stun > 0f) {
            e.stagger = max(e.stagger, if (e.type == EType.BOSS) stun * 0.3f else stun)
            if (e.type != EType.BOSS) { e.state = EState.CHASE; e.timer = 0f }
        }
        if (bleed > 0f) e.bleedT = max(e.bleedT, bleed)
        if (e.type != EType.BOSS) e.x += player.face * 6f
        if (!e.alive) onKill(e)
    }

    private fun onKill(e: Enemy) {
        val base = when (e.type) { EType.GRUNT -> 3f; EType.ELITE -> 12f; EType.BOSS -> 50f }
        maseok += base * grade.rewardMul
        if (e.type == EType.ELITE && rnd.nextFloat() < 0.5f) scrolls += 1
        if (e.type == EType.BOSS) scrolls += 2 + grade.grade / 2
        float(e.x, "마석 +${(base * grade.rewardMul).toInt()}", Color.rgb(120, 220, 255), e.type.h + 20f)
    }

    private fun updateEnemies(dt: Float) {
        val p = player
        for (e in enemies) {
            if (!e.alive) continue
            e.flash = max(0f, e.flash - dt)
            if (e.bleedT > 0f) {
                e.bleedT -= dt; e.hp -= 6f * atkMul * dt
                if (!e.alive) { onKill(e); continue }
            }
            if (e.type == EType.BOSS && !e.phase2 && e.hp < e.maxHp * 0.5f) {
                e.phase2 = true; float(e.x, "격노!", Color.RED, e.type.h + 10f)
            }
            if (e.stagger > 0f) { e.stagger -= dt; continue }
            val dx = p.x - e.x
            val dist = abs(dx)
            val sp = e.type.speed * (if (e.phase2) 1.3f else 1f)
            val wm = if (e.phase2) 0.7f else 1f
            when (e.state) {
                EState.CHASE -> {
                    e.facing = if (dx >= 0) 1 else -1
                    e.idle += dt
                    val canStart = dist <= e.type.range || (e.type == EType.BOSS && e.idle > 2f)
                    if (canStart && p.alive && !escaped) {
                        e.idle = 0f
                        e.pattern = if (e.type == EType.BOSS) (if (dist <= e.type.range) 0 else 1 + rnd.nextInt(2)) else 0
                        e.state = EState.WINDUP
                        e.timer = (if (e.type == EType.BOSS) (if (e.pattern == 0) 0.8f else 0.65f) else e.type.windup) * wm
                        e.hitDone = false; e.credited = false
                    } else if (dist > e.type.range * 0.8f) e.x += e.facing * sp * dt
                }
                EState.WINDUP -> {
                    e.timer -= dt
                    if (e.timer <= 0f) {
                        e.state = EState.ATTACK
                        e.timer = if (e.pattern == 1) 0.5f else 0.15f
                        if (e.pattern == 2) {
                            val d = e.facing.toFloat()
                            projs.add(Proj(e.x + d * 40f, 18f, d * 300f, e.type.dmg * e.dmgMul * 0.8f, false, 3f))
                            projs.add(Proj(e.x + d * 40f, 60f, d * 300f, e.type.dmg * e.dmgMul * 0.8f, false, 3f))
                            if (e.phase2) projs.add(Proj(e.x + d * 40f, 38f, d * 380f, e.type.dmg * e.dmgMul * 0.8f, false, 3f))
                            e.hitDone = true
                        }
                    }
                }
                EState.ATTACK -> {
                    e.timer -= dt
                    if (e.pattern == 1) e.x = (e.x + e.facing * 430f * dt).coerceIn(10f, ROOM_W - 10f)
                    if (!e.hitDone) {
                        val reach = if (e.type == EType.BOSS && e.pattern == 0) e.type.range * 1.2f else e.type.range
                        val inRange = abs(p.x - e.x) <= reach + 10f && p.z < (if (e.pattern == 1) 25f else 45f)
                        if (inRange) {
                            if (p.invuln > 0f && p.dodgeT > 0f && !e.credited) {
                                e.credited = true; p.qi = min(100f, p.qi + 15f)
                                float(p.x, "회피!", Color.rgb(160, 255, 180), 60f)
                            } else if (p.invuln <= 0f) {
                                hurtPlayer(e.type.dmg * e.dmgMul, e)
                                e.hitDone = true
                            }
                        } else if (e.pattern != 1) e.hitDone = true
                    }
                    if (e.timer <= 0f) {
                        e.state = EState.RECOVER
                        e.timer = e.type.recover * (if (e.phase2) 0.7f else 1f)
                    }
                }
                EState.RECOVER -> { e.timer -= dt; if (e.timer <= 0f) e.state = EState.CHASE }
            }
        }
    }

    private fun updateProjs(dt: Float) {
        val p = player
        val pi = projs.iterator()
        while (pi.hasNext()) {
            val pr = pi.next()
            pr.x += pr.vx * dt; pr.life -= dt
            var remove = pr.life <= 0f || pr.x < 0f || pr.x > ROOM_W
            if (!remove) {
                if (pr.fromPlayer) {
                    for (e in enemies) {
                        if (e.alive && abs(e.x - pr.x) < e.type.w / 2f + 12f) {
                            damageEnemy(e, pr.dmg, pr.stun, 0f); remove = true; break
                        }
                    }
                } else if (p.alive && abs(p.x - pr.x) < 18f && abs(p.z - (pr.z - 18f)) < 40f) {
                    if (p.invuln <= 0f) { hurtPlayer(pr.dmg, null); remove = true }
                }
            }
            if (remove) pi.remove()
        }
    }

    /** 기획서 14장: 회피·막기·패링 */
    private fun hurtPlayer(raw: Float, e: Enemy?) {
        val p = player
        var dmg = raw
        if (p.blocking) {
            if (p.blockT <= 0.2f) {
                e?.let { it.stagger = 1.2f; it.state = EState.CHASE; it.timer = 0f }
                p.qi = min(100f, p.qi + 25f); p.st = min(p.maxSt, p.st + 15f)
                float(p.x, "패링!", Color.rgb(255, 240, 120), 60f)
                return
            }
            p.st -= 20f
            dmg = raw * 0.3f
            if (p.st <= 0f) { p.st = 0f; p.stunned = 0.8f; dmg = raw * 0.6f; float(p.x, "방어 파괴", Color.RED, 60f) }
        }
        p.hp -= dmg
        p.invuln = 0.5f
        p.pending = null
        if (p.talisman <= 0f) p.act = min(p.act, 0.2f)
        float(p.x, "-" + dmg.toInt(), Color.rgb(255, 90, 90), 60f)
        if (p.hp <= 0f) { p.hp = 0f; dead = true }
    }

    private fun float(x: Float, s: String, c: Int, h: Float = 60f) {
        texts.add(FloatText(x, GROUND - h, s, c))
    }
}
