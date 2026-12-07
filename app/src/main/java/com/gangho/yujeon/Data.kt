package com.gangho.yujeon

import android.graphics.Color

/** 기획서 6장: 게이트 등급 (색상=위험도). 세부 수치는 밸런스 단계에서 조정. */
enum class GateGrade(
    val grade: Int, val label: String, val color: Int,
    val hpMul: Float, val dmgMul: Float, val rewardMul: Float,
    val power: Int, val desc: String
) {
    WHITE(1, "흰색 1급", Color.rgb(235, 235, 235), 1.0f, 1.0f, 1.0f, 30, "입문 구역"),
    YELLOW(2, "노란색 2급", Color.rgb(235, 200, 60), 1.5f, 1.3f, 1.8f, 60, "협동 권장"),
    RED(3, "빨간색 3급", Color.rgb(210, 60, 55), 2.2f, 1.7f, 3.0f, 100, "문파 지원 권장"),
    INDIGO(4, "남색 4급", Color.rgb(60, 80, 200), 3.2f, 2.2f, 5.0f, 160, "정예 전력 필요"),
    BLACK(5, "검정색 5급", Color.rgb(30, 30, 35), 4.5f, 3.0f, 9.0f, 250, "문파 존망 위협")
}

/** 기획서 16장: 무공 계열 (초기 구현: 검법·도법·권법) */
enum class School(val label: String) { SWORD("검법"), BLADE("도법"), FIST("권법") }

enum class SkillKind { MELEE, PROJECTILE, DASH, AOE }

/** 무공 1개. 시전시간·후딜레이·내공소모를 구분 (기획서 14장). */
data class Skill(
    val name: String, val kind: SkillKind,
    val dmg: Int, val range: Float, val cost: Int, val cooldown: Float,
    val windup: Float, val recovery: Float,
    val stun: Float = 0f, val bleed: Float = 0f
)

data class SchoolKit(val school: School, val basic: Skill, val skill1: Skill, val skill2: Skill, val ultimate: Skill)

object Kits {
    val sword = SchoolKit(
        School.SWORD,
        Skill("속검", SkillKind.MELEE, 10, 70f, 0, 0.0f, 0.05f, 0.18f),
        Skill("검기", SkillKind.PROJECTILE, 18, 360f, 15, 1.2f, 0.10f, 0.20f),
        Skill("섬광돌진", SkillKind.DASH, 22, 180f, 20, 2.5f, 0.05f, 0.25f),
        Skill("만검귀종", SkillKind.AOE, 70, 190f, 0, 0f, 0.20f, 0.45f, stun = 0.8f)
    )
    val blade = SchoolKit(
        School.BLADE,
        Skill("횡베기", SkillKind.MELEE, 22, 80f, 0, 0.0f, 0.18f, 0.35f, bleed = 3f),
        Skill("파갑강타", SkillKind.MELEE, 36, 85f, 20, 3.0f, 0.30f, 0.40f, stun = 1.0f),
        Skill("회천도", SkillKind.AOE, 28, 130f, 25, 3.5f, 0.15f, 0.35f, bleed = 3f),
        Skill("패왕참", SkillKind.MELEE, 120, 130f, 0, 0f, 0.35f, 0.55f, stun = 1.2f)
    )
    val fist = SchoolKit(
        School.FIST,
        Skill("직권", SkillKind.MELEE, 12, 52f, 0, 0.0f, 0.05f, 0.22f),
        Skill("연환권", SkillKind.MELEE, 30, 58f, 15, 2.0f, 0.08f, 0.30f, stun = 0.4f),
        Skill("승룡권", SkillKind.MELEE, 34, 60f, 20, 3.0f, 0.10f, 0.35f, stun = 1.5f),
        Skill("금강나한", SkillKind.AOE, 80, 150f, 0, 0f, 0.20f, 0.50f, stun = 1.0f)
    )
    fun of(s: School) = when (s) { School.SWORD -> sword; School.BLADE -> blade; School.FIST -> fist }
}

/** 기획서 20~23장: 문파원(제자). 단순 유닛이 아닌 성격·관계를 가진 인물로 확장 예정. */
class Disciple(
    val name: String, val school: School, val personality: String,
    var power: Int, var morale: Int = 70, var injured: Boolean = false,
    var affinity: Int = 10, var alive: Boolean = true
)

/** 문파 (정파 5개 + 사파) 중 초기 3개만 초안에 등록. 정식 기획서에서 확정 시 교체. */
data class Sect(val id: String, val name: String, val side: String, val philosophy: String, val bonusSchool: School)

object Sects {
    val list = listOf(
        Sect("sorim", "소림(少林)", "정파", "대기만성. 인력·시설 축적형", School.FIST),
        Sect("wudang", "무당(武當)", "정파", "내공 운용·장기 연구형", School.SWORD),
        Sect("hyeolmaek", "혈맥회", "사파", "초반 강세, 조직 안정성 낮음", School.BLADE)
    )
}

/** 기획서 38장 프로토타입 검증용: 영구 진행 데이터 (저장 대상) */
class Meta {
    var maseok = 0               // 마석 (개인 흡수 / 문파 투자)
    var scrolls = 0              // 비급 조각
    var atkLv = 0                // 개인 흡수: 공격
    var hpLv = 0                 // 개인 흡수: 체력
    var school = School.SWORD
    var reputation = 0           // 평판 (문파 가입 조건)
    var sectId: String? = null   // 가입 문파
    var sectLv = 0               // 문파 상징물 레벨
    var dojoLv = 0               // 수련장
    var supplyLv = 0             // 보급소
    var clearedMax = 0           // 클리어한 최고 게이트 등급
    var injuryNext = false       // 귀환부 위급 사용 → 다음 출정 부상
    val disciples = mutableListOf<Disciple>()
    var deadDisciples = 0
}
