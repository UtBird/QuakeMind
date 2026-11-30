package com.quakemind.feature.profile

import com.quakemind.core.model.UserSession

data class ProfileUiState(
    val session: UserSession? = null,
    /** null = canlı sunucu; değilse yerel sunucunun adresi (J-196). */
    val yerelSunucu: String? = null,
)
