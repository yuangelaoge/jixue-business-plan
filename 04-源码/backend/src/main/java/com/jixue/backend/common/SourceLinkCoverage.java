package com.jixue.backend.common;

import com.jixue.backend.domain.SourceLinkEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

public final class SourceLinkCoverage {

    private SourceLinkCoverage() {
    }

    public static int coveredLength(List<SourceLinkEntity> links, int start, int end) {
        return coveredLength(links, start, end, link -> true);
    }

    public static int coveredLength(List<SourceLinkEntity> links,
                                    int start,
                                    int end,
                                    Predicate<SourceLinkEntity> filter) {
        int safeStart = Math.max(0, start);
        int safeEnd = Math.max(safeStart, end);
        if (links == null || links.isEmpty() || safeEnd <= safeStart) {
            return 0;
        }

        List<int[]> ranges = new ArrayList<>();
        for (SourceLinkEntity link : links) {
            if (link == null || filter != null && !filter.test(link)) {
                continue;
            }
            int left = Math.max(safeStart, safeStart(link));
            int right = Math.min(safeEnd, safeEnd(link));
            if (right > left) {
                ranges.add(new int[]{left, right});
            }
        }
        if (ranges.isEmpty()) {
            return 0;
        }

        ranges.sort(Comparator.comparingInt(range -> range[0]));
        int covered = 0;
        int currentStart = ranges.get(0)[0];
        int currentEnd = ranges.get(0)[1];
        for (int i = 1; i < ranges.size(); i++) {
            int[] range = ranges.get(i);
            if (range[0] > currentEnd) {
                covered += currentEnd - currentStart;
                currentStart = range[0];
                currentEnd = range[1];
                continue;
            }
            currentEnd = Math.max(currentEnd, range[1]);
        }
        covered += currentEnd - currentStart;
        return covered;
    }

    public static double coverageRatio(List<SourceLinkEntity> links, int start, int end) {
        return coverageRatio(links, start, end, link -> true);
    }

    public static double coverageRatio(List<SourceLinkEntity> links,
                                       int start,
                                       int end,
                                       Predicate<SourceLinkEntity> filter) {
        int safeStart = Math.max(0, start);
        int safeEnd = Math.max(safeStart, end);
        int spanLength = safeEnd - safeStart;
        if (spanLength == 0) {
            return 0D;
        }
        return Math.min(1D, coveredLength(links, safeStart, safeEnd, filter) * 1D / spanLength);
    }

    public static int safeStart(SourceLinkEntity link) {
        return Math.max(0, link == null || link.getStartPos() == null ? 0 : link.getStartPos());
    }

    public static int safeEnd(SourceLinkEntity link) {
        int start = safeStart(link);
        int end = link == null || link.getEndPos() == null ? start : link.getEndPos();
        return Math.max(start, end);
    }
}
