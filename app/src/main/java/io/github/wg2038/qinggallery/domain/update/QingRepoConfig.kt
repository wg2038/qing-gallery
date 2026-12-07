package io.github.wg2038.qinggallery.domain.update

/**
 * Centralized upstream author & GitHub repository metadata used by the About screen,
 * Commit History timeline, and in-app GitHub Releases updater.
 */
object QingRepoConfig {
    const val GITHUB_OWNER = "wg2038"
    const val GITHUB_REPO = "qing-gallery"
    const val AUTHOR_NAME = "wg2038"
    const val AUTHOR_AVATAR_URL = "https://github.com/wg2038.png"
    const val AUTHOR_AVATAR_CDN_URL = "https://avatars.githubusercontent.com/wg2038"
    const val AUTHOR_PROFILE_URL = "https://github.com/wg2038"
    const val REPO_HTML_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO"
    const val COMMITS_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/commits?per_page=20"
    const val RELEASES_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases?per_page=10"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    const val LICENSE_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/blob/main/LICENSE"
}
