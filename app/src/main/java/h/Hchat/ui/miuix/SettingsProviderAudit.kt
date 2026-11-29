package h.Hchat.ui.miuix

import h.Hchat.ui.FeatureSettingsProvider

/** 设置页白名单审计：找出已注册但未归入任何分组的 Provider。 */
internal fun ungroupedSettingProviderIds(
    providers: List<FeatureSettingsProvider>,
    groups: List<FeatureGroupEntry>,
    hiddenIds: Set<String>
): List<String> {
    val grouped = groups.flatMap { it.providers }.map { it.featureId() }.toSet()
    return providers.map { it.featureId() }
        .filterNot { it in grouped || it in hiddenIds }
        .distinct()
        .sorted()
}
