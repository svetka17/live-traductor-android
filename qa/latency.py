"""Aggregate manual measurements in milliseconds. Use public case IDs only."""
import csv
import math
import statistics
import sys
from collections import defaultdict
from pathlib import Path


def summarize(rows):
    groups = defaultdict(lambda: defaultdict(list))
    for row in rows:
        key = (row["direction"], row["run"])
        group = groups[key]
        group["cases"].append(row["id"])
        start, end = int(row["speech_start"]), int(row["speech_end"])
        if end < start:
            raise ValueError(row["id"])
        final = row["final_visible"]
        first = row["meaning_visible"] or final
        for metric, value, base in (
            ("asr", row["source_visible"], start),
            ("first_mt", first, start),
            ("final_mt", final, end),
            ("inference", row["inference_ms"], 0),
        ):
            if value:
                if int(value) < base:
                    raise ValueError(f"{row['id']} invalid {metric}")
                group[metric].append(int(value) - base)
    for (direction, run), group in sorted(groups.items()):
        for metric in ("asr", "first_mt", "final_mt", "inference"):
            values = sorted(group[metric])
            n = len(values)
            yield [direction, run, metric, n, len(group["cases"]) - n,
                   statistics.median(values) if n else "",
                   values[math.ceil(0.95 * n) - 1] if n else ""]


if __name__ == "__main__":
    with Path(sys.argv[1]).open(encoding="utf-8-sig") as src:
        writer = csv.writer(sys.stdout, delimiter="\t", lineterminator="\n")
        writer.writerow(["direction", "run", "metric", "n", "missing", "p50_ms", "p95_ms"])
        writer.writerows(summarize(csv.DictReader(src, delimiter="\t")))
