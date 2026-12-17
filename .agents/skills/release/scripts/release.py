"""从当前提交创建发布分支和标签。传入 --publish 和完整提交号时执行推送。"""

import argparse
import subprocess
import sys


def git(*args):
    """保留 Git 的错误输出，任一命令失败即停止后续步骤。"""
    result = subprocess.run(["git", *args], stdout=subprocess.PIPE, check=True)
    return result.stdout.decode("utf-8", errors="replace").rstrip("\r\n")


def remote_refs(url, *patterns):
    """查询实际推送地址，避免把抓取地址上的引用当作发布结果。"""
    lines = git("ls-remote", "--refs", "--", url, *patterns).splitlines()
    return {ref: oid for oid, ref in (line.split("\t") for line in lines)}


def check_available(scope, targets, existing):
    """同一命名空间内，Git 不允许 releases 和 releases/v1 同时存在。"""
    for target in targets:
        for ref in existing:
            if ref == target or ref.startswith(target + "/") or target.startswith(ref + "/"):
                sys.exit(f"{scope}引用 {ref} 与待创建的 {target} 冲突，停止发布。")


def main():
    """预检和发布共用检查，执行时重新比对提交号和远端状态。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("branch_name", nargs="?", help="新分支名")
    parser.add_argument("tag_name", nargs="?", help="新标签名，默认与分支同名")
    parser.add_argument("--branch", help="单独指定新分支名")
    parser.add_argument("--tag", help="单独指定新标签名")
    parser.add_argument("--remote", default="origin", help="已配置的远端名，默认 origin")
    parser.add_argument("--publish", metavar="SHA", help="仅发布与预检完整提交号一致的 HEAD")
    args = parser.parse_args()
    if args.branch_name is not None:
        if args.branch is not None or args.tag is not None:
            parser.error("位置参数与 --branch、--tag 不能同时使用。")
        args.branch = args.branch_name
        args.tag = args.tag_name if args.tag_name is not None else args.branch_name
    if not args.branch or not args.tag:
        parser.error("请提供分支名和可选的标签名，或同时指定 --branch 和 --tag。")

    commit = git("rev-parse", "--verify", "HEAD^{commit}")
    branch = f"refs/heads/{args.branch}"
    tag = f"refs/tags/{args.tag}"
    refs = (branch, tag)
    print(f"HEAD {commit} -> {args.remote}  {branch}  {tag}", flush=True)
    if args.publish is not None and args.publish != commit:
        sys.exit("HEAD 与预检提交号不一致，请重新核对发布目标。")
    if git("--no-optional-locks", "status", "--porcelain", "-uall", "--ignore-submodules=none"):
        sys.exit("存在未提交或未跟踪的文件，请先检查 git status。")
    if git("check-ref-format", "--branch", args.branch) != args.branch:
        sys.exit("请直接指定分支名，不使用切换历史表达式。")
    if args.tag.startswith("-") or not args.tag:
        sys.exit("标签名不能为空或以连字符开头。")
    git("check-ref-format", tag)
    local = git("for-each-ref", "--format=%(refname)", "refs/heads", "refs/tags")
    check_available("本地", refs, local.splitlines())

    urls = git("remote", "get-url", "--push", "--all", "--", args.remote).splitlines()
    mirror = git("config", "--bool", "--default=false", "--get", f"remote.{args.remote}.mirror")
    if len(urls) != 1 or mirror == "true":
        sys.exit("请选择只有一个推送地址的非镜像远端。")
    check_available("远端", refs, remote_refs(urls[0], "refs/heads/*", "refs/tags/*"))
    if git("rev-parse", "HEAD") != commit:
        sys.exit("检查期间 HEAD 已变化，请重新核对发布目标。")
    if args.publish is None:
        print("预检通过，未创建或推送任何引用。")
        return

    git("switch", "--no-track", "-c", args.branch, commit)
    git("tag", "--", args.tag, commit)
    if git("rev-parse", branch, f"{tag}^{{commit}}").splitlines() != [commit, commit]:
        sys.exit("本地分支或标签偏离预检提交，未推送。")

    # 空期望值只允许创建，防止预检后出现的同名远端分支被快进。
    # 禁用自动跟随标签和递归推送，避免本次发布夹带其他引用。
    expected = {branch: commit, tag: git("rev-parse", tag)}
    git(
        "push", "--atomic", "--set-upstream", "--no-follow-tags", "--recurse-submodules=no",
        f"--force-with-lease={branch}:", f"--force-with-lease={tag}:",
        "--", args.remote, f"{branch}:{branch}", f"{tag}:{tag}",
    )
    # ls-remote 也会返回后缀匹配项，核验时只认两个完整的引用名。
    published = remote_refs(urls[0], *refs)
    actual = {ref: published.get(ref) for ref in refs}
    if actual != expected:
        sys.exit(f"远端核验失败，请检查发布状态。预期 {expected}，实际 {actual}")
    print(f"远端核验通过，分支和标签均指向 {commit}。")


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as exc:
        sys.exit(f"Git 命令失败（退出码 {exc.returncode}），请核对本地和远端状态。")
