package pub.tushflix.ui

/** One look of page 1 of the item screen (R3.2b): column width, place of the people rows, plot size. */
internal data class PlotStep(val wide: Boolean, val peopleInRow: Boolean, val plotSp: Int)

/** In the order of preference: the first one that holds the whole plot wins. */
internal val PLOT_STEPS: List<PlotStep> = listOf(
    PlotStep(wide = false, peopleInRow = false, plotSp = 16),
    PlotStep(wide = false, peopleInRow = false, plotSp = 15),
    PlotStep(wide = false, peopleInRow = false, plotSp = 14),
    PlotStep(wide = true, peopleInRow = false, plotSp = 16),
) + listOf(16, 15, 14, 13, 12).map { PlotStep(wide = true, peopleInRow = true, plotSp = it) }

/** [missingHeight] = px that the content of [step] stands out of the page; 0 when it fits. */
internal data class PlotChoice<S>(val step: S, val missingHeight: Int)

/**
 * The first of [steps] whose [contentHeight] fits [pageHeight], else the last one with what it lacks.
 * [kept] = the step on screen: it stays while it still fits. The step measured last is the chosen one.
 */
internal fun <S> choosePlotStep(steps: List<S>, pageHeight: Int, kept: S? = null, contentHeight: (S) -> Int): PlotChoice<S> {
    if (kept != null && contentHeight(kept) <= pageHeight) return PlotChoice(kept, 0)
    var height = 0
    for (step in steps) {
        height = contentHeight(step)
        if (height <= pageHeight) return PlotChoice(step, 0)
    }
    return PlotChoice(steps.last(), height - pageHeight)
}
