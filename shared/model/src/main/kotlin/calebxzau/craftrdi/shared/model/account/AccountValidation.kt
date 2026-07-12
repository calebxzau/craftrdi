package calebxzau.craftrdi.shared.model.account

fun playerNameValidationError(name: String): String? {
    if (!name.allPlayerNameCodePointsValid()) {
        return "昵称只能包含字母数字汉字_"
    }
    val length = name.displayLength()
    return if (length in 3..24) {
        null
    } else {
        "昵称长度应在3~24，当前为${length}（一个汉字算两个）"
    }
}

fun qqValidationError(qq: String): String? =
    if (qq.length in 5..10 && qq.all { it in '0'..'9' }) {
        null
    } else {
        "QQ号格式不正确"
    }

fun passwordValidationError(password: String): String? =
    if (password.length in 6..16) {
        null
    } else {
        "密码长度须在6~16个字符"
    }

private fun String.allPlayerNameCodePointsValid(): Boolean {
    if (isEmpty()) return false
    var index = 0
    while (index < length) {
        val codePoint = codePointAt(index)
        if (!codePoint.isPlayerNameCodePoint()) return false
        index += Character.charCount(codePoint)
    }
    return true
}

private fun Int.isPlayerNameCodePoint(): Boolean =
    this in 'a'.code..'z'.code ||
        this in 'A'.code..'Z'.code ||
        this in '0'.code..'9'.code ||
        this == '_'.code ||
        this in 0x4E00..0x9FFF ||
        this in 0x3400..0x4DBF ||
        this in 0x20000..0x2A6DF ||
        this in 0x2A700..0x2B73F ||
        this in 0x2B740..0x2B81F ||
        this in 0x2B820..0x2CEAF ||
        this in 0xF900..0xFAFF ||
        this in 0x2F800..0x2FA1F

private fun String.displayLength(): Int {
    var length = 0
    var index = 0
    while (index < this.length) {
        val codePoint = codePointAt(index)
        length += if (codePoint.isWideCodePoint()) 2 else 1
        index += Character.charCount(codePoint)
    }
    return length
}

private fun Int.isWideCodePoint(): Boolean =
    this in 0x4E00..0x9FFF ||
        this in 0x3400..0x4DBF ||
        this in 0x20000..0x2A6DF ||
        this in 0x2A700..0x2B73F ||
        this in 0x2B740..0x2B81F ||
        this in 0x2B820..0x2CEAF ||
        this in 0xAC00..0xD7A3 ||
        this in 0x1100..0x11FF ||
        this in 0x3130..0x318F ||
        this in 0x3040..0x309F ||
        this in 0x30A0..0x30FF ||
        this in 0x31F0..0x31FF ||
        this in 0x1B000..0x1B0FF ||
        this in 0x3100..0x312F ||
        this in 0x31A0..0x31BF ||
        this in 0xFF01..0xFF60 ||
        this in 0xFFE0..0xFFE6 ||
        this in 0x3200..0x32FF ||
        this in 0x3300..0x33FF ||
        this in 0xF900..0xFAFF ||
        this in 0x2F800..0x2FA1F ||
        this in 0x1F300..0x1F64F ||
        this in 0x1F680..0x1F6FF ||
        this in 0x1F900..0x1F9FF ||
        this in 0x1FA70..0x1FAFF ||
        this in 0x2600..0x26FF ||
        this in 0x2700..0x27BF
