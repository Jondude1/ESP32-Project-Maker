"""Build-time precompile: build the BenchCore core + library objects into
the cache so the image build fails fast if anything does not compile.
(Replaces a fragile `python3 -c` one-liner that passed a gather() Future
to asyncio.run — asyncio.run needs a coroutine.)"""
import asyncio
import sys

sys.path.insert(0, "/app/server")
import benchcore_server as bc


async def main():
    bc.CACHE_LOCK = asyncio.Lock()
    libs = bc.with_deps(bc.LIBS)
    incs = ["-I", "/app/server/core"] + [
        a
        for l in libs
        if l["type"] == "library"
        for a in ("-I", f"/app/server/libs/{l['dir']}")
    ]
    srcs = [bc.HERE / "core" / "Arduino.cpp", bc.HERE / "core" / "bench_main.cpp"] + [
        s
        for l in libs
        if l["type"] == "library"
        for s in sorted((bc.HERE / "libs" / l["dir"]).glob("*.cpp"))
    ]
    await asyncio.gather(*(bc.ensure_object(s, incs) for s in srcs))


if __name__ == "__main__":
    asyncio.run(main())
