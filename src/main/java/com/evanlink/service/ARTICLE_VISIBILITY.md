# 文章可见性边界

ArticleController 依据管理员身份约束列表 status 和详情访问。
ArticleService.setVisibility 仅修改状态，保留正文、slug、分类和标签。
ArticleRepository / ArticleTagRepository 限制阅读计数与公开标签计数。
完整交互与接口见仓库 docs/ARTICLE_VISIBILITY.md。
