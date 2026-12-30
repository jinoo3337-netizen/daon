package com.daonhaus.field

/**
 * 캘린더 지출 이벤트(제목 `○○ 지출`, 메모에 `자재 조명 20` 같은 줄들)의 메모 파서.
 *
 * 규칙 (기존 현장 지출 미니앱 서버 파서와 동일):
 *  - `합계`로 시작하는 줄은 무시
 *  - 둘째 줄부터(또는 첫 줄이 지출 머리말이 아니면 전체 줄에서) 한 줄에 한 항목
 *  - 줄 끝에 공백으로 붙은 결제방법 약어(회농·카뱅·진우농·제주·현·카페·네페)를 떼어내
 *    결제방법을 정한다. 약어가 없으면 `회사카드`. (통합장부 J열과 동일)
 *  - 줄 끝 숫자: 단위가 없으면 만 원(× 10,000), `원`을 붙이면 원 단위, `만원`도 만 원
 *  - 구분: 자재 / 인건비 / 식비 / 운반/장비 / 운반 / 장비 / 기타
 *  - 인건비는 구분 뒤 나머지를 업체명(vendor)으로, 나머지 구분은 나머지를 항목(detail)으로
 *  - 해석하지 못한 줄은 금액 0 · unparsed=true 로 남겨 화면에서 확인할 수 있게 함
 *
 * 이 파일은 안드로이드 API에 의존하지 않는 순수 Kotlin 이라 JVM에서 그대로 시험할 수 있습니다.
 */
object ExpenseMemoParser {

    private val CATEGORIES = listOf("자재", "인건비", "식비", "운반/장비", "운반", "장비", "기타")
    private val TRAILING_NUMBER = Regex("[0-9]+(?:\\.[0-9]+)?\\s*$")
    private val TRAILING_EXPENSE = Regex("\\s*지출\\s*$")
    private val LINE_PATTERN = Regex("^(.*?)\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(만원|만\\s*원|원)?\\s*$")

    const val DEFAULT_PAY = "회사카드"

    /** 약어 → 결제방법(통합장부 J열 값). 사용자 지정 규칙과 1:1. */
    val PAY_ABBR_TO_NAME: Map<String, String> = linkedMapOf(
        "회농" to "회사농협통장이체",
        "카뱅" to "카카오뱅크",
        "진우농" to "김진우농협",
        "제주" to "제주은행",
        "현" to "현금",
        "카페" to "카카오페이",
        "네페" to "네이버페이"
    )

    data class ExpenseItem(
        val date: String,
        val site: String,
        val category: String,
        val detail: String,
        val vendor: String,
        val amount: Long,
        val raw: String,
        val unparsed: Boolean,
        val pay: String = DEFAULT_PAY,
        val payAbbr: String = ""
    )

    data class ParseResult(
        val site: String,
        val items: List<ExpenseItem>
    )

    /**
     * 줄 끝 결제방법 약어를 떼어낸다.
     * 예: `자재 조명 20 회농` -> (`자재 조명 20`, `회농`)
     * 금액(숫자 또는 `원`) 뒤에 공백으로 붙은 약어만 인정한다.
     */
    fun splitPaymentAbbreviation(line: String): Pair<String, String> {
        val trimmed = line.trim()
        val idx = trimmed.lastIndexOf(' ')
        if (idx <= 0) return trimmed to ""
        val tail = trimmed.substring(idx + 1).trim()
        if (!PAY_ABBR_TO_NAME.containsKey(tail)) return trimmed to ""
        val head = trimmed.substring(0, idx).trim()
        if (head.isEmpty()) return trimmed to ""
        if (!(head.last().isDigit() || head.endsWith("원"))) return trimmed to ""
        return head to tail
    }

    fun parse(summary: String?, description: String?, eventDate: String): ParseResult {
        val safeSummary = summary ?: ""
        val safeDescription = description ?: ""
        val lines = safeDescription.lines().map { it.trim() }.filter { it.isNotEmpty() }

        var site: String
        val bodyLines: List<String>
        if (lines.isNotEmpty()) {
            val first = lines[0]
            if (first.contains("지출") && !TRAILING_NUMBER.containsMatchIn(first)) {
                site = first.replace(TRAILING_EXPENSE, "").trim()
                bodyLines = lines.subList(1, lines.size)
            } else {
                site = safeSummary.replace(TRAILING_EXPENSE, "").trim()
                bodyLines = lines
            }
        } else {
            site = safeSummary.replace(TRAILING_EXPENSE, "").trim()
            bodyLines = emptyList()
        }

        if (site.isEmpty()) site = "현장 미상"

        val items = ArrayList<ExpenseItem>()
        for (raw in bodyLines) {
            if (raw.startsWith("합계")) continue
            val (lineBody, abbr) = splitPaymentAbbreviation(raw)
            val pay = PAY_ABBR_TO_NAME[abbr] ?: DEFAULT_PAY
            val m = LINE_PATTERN.matchEntire(lineBody)
            if (m == null) {
                items.add(ExpenseItem(eventDate, site, "기타", lineBody, "", 0L, raw, true, pay, abbr))
                continue
            }

            val head = m.groupValues[1].trim()
            val numStr = m.groupValues[2]
            val unit = m.groupValues[3].replace(" ", "")
            val value = numStr.toDoubleOrNull() ?: 0.0
            val amount = if (unit == "원") Math.round(value) else Math.round(value * 10000.0)

            var category = "기타"
            var rest = head
            for (cat in CATEGORIES) {
                if (head.startsWith(cat)) {
                    category = cat
                    rest = head.substring(cat.length).trim()
                    break
                }
            }

            var vendor = ""
            val detail: String
            if (category == "인건비") {
                vendor = rest
                detail = "인건비"
            } else if (rest.isEmpty()) {
                detail = category
            } else {
                detail = rest
            }

            items.add(ExpenseItem(eventDate, site, category, detail, vendor, amount, raw, false, pay, abbr))
        }

        return ParseResult(site, items)
    }
}
