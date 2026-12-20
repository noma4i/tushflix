package pub.tushflix.ui

/**
 * Largest plot line count in [minLines]..[maxLines] for which the column content still fits.
 * [plotLines] = lines the plot shows now; each line removed frees [plotLineHeight] px.
 * When even [minLines] does not fit, returns [minLines].
 */
internal fun plotLinesToFit(
    columnHeight: Int,
    contentHeight: Int,
    plotLineHeight: Int,
    plotLines: Int,
    minLines: Int = 3,
    maxLines: Int = 6,
): Int {
    for (n in maxLines downTo minLines) {
        if (contentHeight - (plotLines - n) * plotLineHeight <= columnHeight) return n
    }
    return minLines
}
