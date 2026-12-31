package com.daonhaus.field

/**
 * 캘린더 지출 이벤트(제목 `○○ 지출`, 메모에 `자재 조명 20` 같은 줄들)의 메모 파서.
 *
 * 규칙 (기존 현장 지출 미니앱 서버 파서와 동일):
 *  - `합계`로 시작하는 줄은 무시
 *  - 둘째 줄부터(또는 첫 줄이 지출 머리말이 아니면 전체 줄에서) 한 줄에 한 항목
 *  - 줄 끝에 공백으로 붙은 결제방법 약어(회농·카뱅·진우농·제주·현·카페·네페·미결)를 떼어내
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
        "네페" to "네이버페이",
        "미결" to "미결"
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
        val payAbbr: String = "",
        /** 비어 있지 않은 메모 줄들(제목머리말 포함) 안에서의 0부터 시작하는 줄 번호. */
        val lineIndex: Int = -1
    )

    data class ParseResult(
        val site: String,
        val items: List<ExpenseItem>
    )

    /**
     * 메모 한 줄을 고치거나 지운 뒤의 결과.
     * success=false 이면 error 에 이유(line_not_found · empty_new_line)가 들어 있습니다.
     * removeEvent=true 이면 남은 품목 줄이 0개 — 이벤트 자체를 삭제해야 합니다.
     */
    data class DescriptionRevision(
        val success: Boolean,
        val error: String = "",
        val newDescription: String = "",
        val removeEvent: Boolean = false,
        val remaining: Int = 0,
        val total: Long = 0L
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
        val bodyStart: Int
        if (lines.isNotEmpty()) {
            val first = lines[0]
            if (first.contains("지출") && !TRAILING_NUMBER.containsMatchIn(first)) {
                site = first.replace(TRAILING_EXPENSE, "").trim()
                bodyLines = lines.subList(1, lines.size)
                bodyStart = 1
            } else {
                site = safeSummary.replace(TRAILING_EXPENSE, "").trim()
                bodyLines = lines
                bodyStart = 0
            }
        } else {
            site = safeSummary.replace(TRAILING_EXPENSE, "").trim()
            bodyLines = emptyList()
            bodyStart = 0
        }

        if (site.isEmpty()) site = "현장 미상"

        val items = ArrayList<ExpenseItem>()
        for ((bi, raw) in bodyLines.withIndex()) {
            if (raw.startsWith("합계")) continue
            val lineIdx = bodyStart + bi
            val (lineBody, abbr) = splitPaymentAbbreviation(raw)
            val pay = PAY_ABBR_TO_NAME[abbr] ?: DEFAULT_PAY
            val m = LINE_PATTERN.matchEntire(lineBody)
            if (m == null) {
                items.add(ExpenseItem(eventDate, site, "기타", lineBody, "", 0L, raw, true, pay, abbr, lineIdx))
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

            items.add(ExpenseItem(eventDate, site, category, detail, vendor, amount, raw, false, pay, abbr, lineIdx))
        }

        return ParseResult(site, items)
    }

    // ---- 메모 한 줄 수정/삭제 + 합계 재계산 (순수 Kotlin — JVM 단위 테스트용) ----

    private val TOTAL_LINE_PREFIX = "합계"

    private fun nonEmptyLines(description: String?): List<String> =
        (description ?: "").lines().map { it.trim() }.filter { it.isNotEmpty() }

    private fun hasExpenseHeaderLine(line: String): Boolean =
        line.contains("지출") && !TRAILING_NUMBER.containsMatchIn(line)

    /** 품목 줄들만(제목 머리말 · `합계` 줄 제외). */
    fun itemLines(description: String?): List<String> {
        val lines = nonEmptyLines(description)
        if (lines.isEmpty()) return emptyList()
        val start = if (hasExpenseHeaderLine(lines[0])) 1 else 0
        return lines.subList(start, lines.size).filter { !it.startsWith(TOTAL_LINE_PREFIX) }
    }

    /** 제목 머리말 줄(예: `○○아파트 101호  지출`) — 없으면 null. */
    fun headerLine(description: String?): String? {
        val lines = nonEmptyLines(description)
        if (lines.isEmpty()) return null
        return if (hasExpenseHeaderLine(lines[0])) lines[0] else null
    }

    /** 한 품목 줄의 금액(원). 해석할 수 없으면 0. */
    fun lineAmount(line: String): Long {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith(TOTAL_LINE_PREFIX)) return 0L
        val (lineBody, _) = splitPaymentAbbreviation(trimmed)
        val m = LINE_PATTERN.matchEntire(lineBody) ?: return 0L
        val value = m.groupValues[2].toDoubleOrNull() ?: return 0L
        val unit = m.groupValues[3].replace(" ", "")
        return if (unit == "원") Math.round(value) else Math.round(value * 10000.0)
    }

    private fun formatWon(amount: Long): String {
        val digits = Math.abs(amount).toString()
        val sb = StringBuilder()
        for ((i, ch) in digits.withIndex()) {
            if (i > 0 && (digits.length - i) % 3 == 0) sb.append(',')
            sb.append(ch)
        }
        return (if (amount < 0) "-" else "") + sb.toString()
    }

    /** 앱이 보내는 형식과 동일하게: [머리말, 빈 줄] + 품목 줄들 + 빈 줄 + `합계 N원`. */
    private fun buildDescription(header: String?, items: List<String>, total: Long): String {
        val parts = ArrayList<String>()
        if (header != null) {
            parts.add(header)
            parts.add("")
        }
        parts.addAll(items)
        parts.add("")
        parts.add("$TOTAL_LINE_PREFIX ${formatWon(total)}원")
        return parts.joinToString("\n")
    }

    /** 설명 메모에서 oldLine 한 줄을 newLine 으로 바꾸고 합계를 다시 계산한 설명을 만든다. */
    fun updateLineInDescription(description: String?, oldLine: String, newLine: String): DescriptionRevision {
        val target = oldLine.trim()
        val replacement = newLine.trim()
        if (target.isEmpty()) return DescriptionRevision(false, "empty_old_line")
        if (replacement.isEmpty()) return DescriptionRevision(false, "empty_new_line")
        val items = itemLines(description).toMutableList()
        val idx = items.indexOfFirst { it == target }
        if (idx < 0) return DescriptionRevision(false, "line_not_found")
        items[idx] = replacement
        val total = items.sumOf { lineAmount(it) }
        return DescriptionRevision(
            success = true,
            newDescription = buildDescription(headerLine(description), items, total),
            removeEvent = false,
            remaining = items.size,
            total = total
        )
    }

    /**
     * 설명 메모에서 oldLine 한 줄을 지운다.
     * 남은 품목 줄이 있으면 합계를 다시 계산한 설명을, 0개면 removeEvent=true 를 돌려준다.
     */
    fun deleteLineFromDescription(description: String?, oldLine: String): DescriptionRevision {
        val target = oldLine.trim()
        if (target.isEmpty()) return DescriptionRevision(false, "empty_old_line")
        val items = itemLines(description).toMutableList()
        val idx = items.indexOfFirst { it == target }
        if (idx < 0) return DescriptionRevision(false, "line_not_found")
        items.removeAt(idx)
        if (items.isEmpty()) {
            return DescriptionRevision(success = true, removeEvent = true, remaining = 0, total = 0L)
        }
        val total = items.sumOf { lineAmount(it) }
        return DescriptionRevision(
            success = true,
            newDescription = buildDescription(headerLine(description), items, total),
            removeEvent = false,
            remaining = items.size,
            total = total
        )
    }
}
