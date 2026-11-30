# 请求安全边界

POS：登录和简历校验限速、敏感接口缓存及响应安全头。
INPUT：Servlet 请求真实连接地址；不信任客户端 X-Forwarded-For。
OUTPUT：LoginRateLimitFilter（429、Retry-After、no-store、no-referrer）。

单进程内存限流，重启计数重置。当前每来源 10 次/分钟、每接口全局 60 次/分钟。
上线和回归说明见 docs/SECURITY_HARDENING_20261127.txt。
