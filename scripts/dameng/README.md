# 达梦（DM）远程执行脚本

本机与达梦环境之间网络慢且不稳定，所以 SQLancer **在远端机器上运行**（最好就是 DM 所在主机）。本机只负责：编译、推送、启动、定时取回报告。所有网络操作都会自动重试（指数退避），文件传输可断点续传，启动操作是幂等的（重试不会重复启动）。

## 一次性准备

1. `cp remote.env.example remote.env`，按实际填写（`remote.env` 已在 .gitignore 中）。
2. 远端需要：bash、rsync、Java 11+、能连 DM 的网络。可以免密 ssh 登录（BatchMode，不会弹出密码提示）。
3. `DM_JDBC_JAR` 指向与服务端版本匹配的 DM JDBC 驱动 jar（由用户提供，不走 Maven）。
4. `./doctor.sh`：检查 ssh、rsync、Java、已部署的 jar 和驱动、DM 端口。

## 日常流程

```bash
./deploy.sh                       # 本地 mvn package，推送 sqlancer jar（约 4 MB）+ 驱动 + 远端脚本 + 连接配置
RUN=$(./run.sh --num-threads 4 --timeout-seconds 3600 dameng --oracle NOREC)   # 立即返回 run id
./status.sh                       # 所有 run 的状态（输出很小，可以频繁调用）
./fetch.sh                        # 拉回 summary、每个 run 的元数据/stdout 尾部/bug 日志
python3 report.py "$LOCAL_REPORT_DIR"   # 生成 REPORT.md
./watch.sh 15                     # 常驻：每 15 分钟 fetch + report；网络断了下次再试，不退出
./stop.sh "$RUN"
```

`--host/--port/--username/--password`（以及可选的 `--connection-url`）由远端 `launch.sh` 从 `conf/dm.env` 自动加上，命令行里不用写。

## 远端目录结构（`$REMOTE_DIR`）

```
app/sqlancer-<sha256前12位>.jar   按内容命名，正在跑的任务不受新部署影响
app/current.jar -> 最新部署的 jar
app/driver/*.jar                  DM JDBC 驱动
bin/launch.sh summary.sh stop.sh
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
