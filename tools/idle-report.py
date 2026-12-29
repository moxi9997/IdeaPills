"""Compare two idle-power.sh endpoints. CPU percent uses one core as 100%."""
import re
import sys
from pathlib import Path


def summarize(raw):
    clock = re.search(r"ticks_per_second=(\d+)", raw)
    if not clock:
        raise ValueError("Missing device clock rate")
    hz = int(clock[1])

    def endpoints(pattern, cast):
        values = [cast(x) for x in re.findall(pattern, raw, re.M)]
        if len(values) != 2:
            raise ValueError(f"Need two values for {pattern}")
        return values

    ids = endpoints(r"^pid=(\d+ start_ticks=\d+)", str)
    if ids[0] != ids[1]:
        raise ValueError("Process changed during sampling")
    first, last = endpoints(r"^uptime_s=([0-9.]+)", float)
    start, end = endpoints(r"cpu_ticks=(\d+)", int)
    if hz <= 0 or last <= first or end < start:
        raise ValueError("Invalid time interval")
    cpu = (end - start) / hz
    summary = (f"elapsed {last-first:.2f}s, CPU {cpu:.2f}s "
               f"({100*cpu/(last-first):.3f}% of one core)")
    if "mWakefulness=" not in raw and "TOTAL PSS:" not in raw:
        return summary
    states = endpoints(r"mWakefulness=(\w+)", str)
    pss = endpoints(r"TOTAL PSS:\s+(\d+)", int)
    return (f"{states[0]} -> {states[1]}, {summary}, "
            f"PSS {pss[0]/1024:.2f} -> {pss[1]/1024:.2f} MiB")


if __name__ == "__main__":
    for name in sys.argv[1:]:
        print(name, summarize(Path(name).read_text()))
