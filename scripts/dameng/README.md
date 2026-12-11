# 达梦（DM）远程执行脚本

本机与达梦环境之间网络慢且不稳定，所以 SQLancer **在远端机器上运行**（最好就是 DM 所在主机）。本机只负责：编译、推送、启动、定时取回报告。所有网络操作都会自动重试（指数退避），文件传输可断点续传，启动操作是幂等的（重试不会重复启动）。

## 一次性准备

1. `cp remote.env.example remote.env`，按实际填写（`remote.env` 已在 .gitignore 中）。
2. 远端需要：bash、rsync、Java 11+、Maven 3.6+（远端编译用，`~/.m2/settings.xml` 配置国内镜像）、能连 DM 的网络。可以免密 ssh 登录（BatchMode，不会弹出密码提示）。
3. DM JDBC 驱动：`REMOTE_DM_JDBC_JAR` 指向远端已有的驱动（DM 安装目录 `drivers/jdbc/` 下），或用 `DM_JDBC_JAR` 从本机推送。不走 Maven。
4. `./doctor.sh`：检查 ssh、rsync、Java、已部署的 jar 和驱动、DM 端口。

## 日常流程

```bash
./deploy.sh                       # 同步源码增量（几 KB），在远端用 Maven 编译；--local-build 则本地编译后推送 jar（约 4 MB，慢）
RUN=$(./run.sh --num-threads 4 --timeout-seconds 3600 dameng --oracle NOREC)   # 立即返回 run id
./status.sh                       # 所有 run 的状态（输出很小，可以频繁调用）
./fetch.sh                        # 拉回 summary、每个 run 的元数据/stdout 尾部/bug 日志
python3 report.py "$LOCAL_REPORT_DIR"   # 生成 REPORT.md
./watch.sh 15                     # 常驻：每 15 分钟 fetch + report；网络断了下次再试，不退出
./stop.sh "$RUN"
ssh root@HOST /opt/sqlancer-dm/bin/triage.sh "$RUN" 2   # 在远端按 DM 报错信息分组统计，每组给 2 个例子（输出很小）
ssh root@HOST /opt/sqlancer-dm/bin/replay.sh "$RUN" database0  # 用 JDBC 重放一个 bug 日志（模式 REPLAY_DATABASE0），
                                                                # 与 SQLancer 执行的完全一致；再执行各条比较查询，打印行数/单值
ssh root@HOST /opt/sqlancer-dm/bin/repro.sh "$RUN" database0   # 同上，但用 disql（模式 REPRO_DATABASE0），便于之后手工化简
echo 'SELECT * FROM V$VERSION;' | ./sql.sh            # 用 disql 以管理员身份执行 SQL（自动追加 EXIT，有超时）
```

长时间运行建议加 `--log-each-select false --num-queries 20000`：不写逐语句日志（否则每线程每分钟几十 MB），并且每 2 万条查询换一个数据库。

`--host/--port/--username/--password`（以及可选的 `--connection-url`）由远端 `launch.sh` 从 `conf/dm.env` 自动加上，命令行里不用写。

## 远端目录结构（`$REMOTE_DIR`）

```
build/                            同步过来的源码和远端编译产物（build.log）
app/sqlancer-<sha256前12位>.jar   按内容命名，正在跑的任务不受新部署影响
app/current.jar -> 最新部署的 jar
app/driver/*.jar                  DM JDBC 驱动
bin/launch.sh summary.sh stop.sh triage.sh repro.sh replay.sh Replay.java
conf/dm.env                       连接配置（600 权限）
runs/<run id>/                    cmd.txt jar.txt pid started_at finished_at exit_code stdout.log stdout.tail logs/dameng/...
```

## 取回什么、不取回什么

`fetch.sh` 跳过 `*-cur.log`（`--log-each-select` 产生的每语句日志，可能很大）、完整的 `stdout.log`（只取 `stdout.tail`）和单个超过 200 MB 的文件。需要时可以用 rsync 单独取。

## 报告里的分类

- **logic**：oracle 发现结果不一致，是候选的逻辑 bug，优先看。
- **connection**：连接断开，可能是服务端崩溃，也可能只是网络问题。
- **unexpected-error**：`DamengErrors` 里没有的错误。可能是预期错误列表漏了，也可能是 bug。

## 注意

- DM 密码会写进远端 `conf/dm.env` 和每个 run 的 `run-inner.sh`（都是仅属主可读），并且会出现在远端的进程命令行里（SQLancer 只接受 `--password` 参数）。请使用测试专用账号。
- 本机是 macOS 自带的 openrsync，远端需安装 rsync。
- `repro.sh` 用 disql 执行：disql 会改写含 `\` 和多字节字符的字符串常量，这类数据上的问题可能无法复现，请用 `replay.sh`（JDBC，单文件 Java 程序，无需编译）。
- `triage.sh` 也会列出运行期间 DM 服务器的崩溃（`$DM_HOME/log/dmhalt_*.dump`）及导致崩溃的 SQL。服务器崩溃后需要手动 `systemctl start DmServiceDAMENG`，运行中的 SQLancer 线程会全部因连接失败而退出。
