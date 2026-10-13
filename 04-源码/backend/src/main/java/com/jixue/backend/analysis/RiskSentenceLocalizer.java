package com.jixue.backend.analysis;

import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class RiskSentenceLocalizer {

    private static final String SCOPE_SENTENCE = "SENTENCE";
    private static final String SCOPE_GLOBAL = "GLOBAL";
    private static final Set<String> GLOBAL_RULES = Set.of("DEADLINE_RUSH", "DECLARATION_MISMATCH");
    private static final Set<String> RANGE_RULES = Set.of("BURST_INSERT", "VERSION_JUMP", "UNSOURCED_LARGE");

    public List<RuleEngine.RiskCandidate> localize(BundleAssembler.SubmissionBundle bundle,
                                                   List<RuleEngine.RiskCandidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }

        List<SentenceSpanSupport.SentenceSpan> sentences = SentenceSpanSupport.split(bundle.finalText());
        List<RuleEngine.RiskCandidate> localized = new ArrayList<>();
        for (RuleEngine.RiskCandidate candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            if (SCOPE_GLOBAL.equalsIgnoreCase(String.valueOf(candidate.evidence().get("scope")))) {
                localized.add(withScope(candidate, SCOPE_GLOBAL));
                continue;
            }
            if (GLOBAL_RULES.contains(candidate.ruleCode())) {
                localized.add(withScope(candidate, SCOPE_GLOBAL));
                continue;
            }
            if ("STYLE_JUMP".equals(candidate.ruleCode())) {
                localized.addAll(localizeStyleJump(bundle, sentences, candidate));
                continue;
            }
            if (RANGE_RULES.contains(candidate.ruleCode())) {
                localized.addAll(localizeBySentenceOverlap(sentences, candidate));
                continue;
            }
            localized.add(withScope(candidate, SCOPE_GLOBAL));
        }
        return dedupe(localized);
    }

    private List<RuleEngine.RiskCandidate> localizeBySentenceOverlap(List<SentenceSpanSupport.SentenceSpan> sentences,
                                                                     RuleEngine.RiskCandidate candidate) {
        if (sentences.isEmpty()) {
            return List.of(withScope(candidate, SCOPE_SENTENCE));
        }

        List<RuleEngine.RiskCandidate> localized = new ArrayList<>();
        SentenceSpanSupport.SentenceSpan bestOverlapSentence = null;
        int bestOverlapChars = -1;
        double bestOverlapRatio = -1D;
        for (SentenceSpanSupport.SentenceSpan sentence : sentences) {
            if (!SentenceSpanSupport.overlaps(sentence.start(), sentence.end(), candidate.startPos(), candidate.endPos())) {
                continue;
            }
            int overlapChars = SentenceSpanSupport.overlapChars(sentence, candidate.startPos(), candidate.endPos());
            int netLength = Math.max(1, SentenceSpanSupport.netLength(sentence));
            double overlapRatio = overlapChars * 1D / netLength;
            if (overlapChars > bestOverlapChars
                    || overlapChars == bestOverlapChars && overlapRatio > bestOverlapRatio) {
                bestOverlapSentence = sentence;
                bestOverlapChars = overlapChars;
                bestOverlapRatio = overlapRatio;
            }
            if (overlapChars < 30 && overlapRatio < 0.35D) {
                continue;
            }
            localized.add(toSentenceCandidate(candidate, sentence));
        }
        if (localized.isEmpty()) {
            if (bestOverlapSentence != null) {
                return List.of(toSentenceCandidate(candidate, bestOverlapSentence));
            }
            return List.of(withScope(candidate, SCOPE_SENTENCE));
        }
        return localized;
    }

    private List<RuleEngine.RiskCandidate> localizeStyleJump(BundleAssembler.SubmissionBundle bundle,
                                                             List<SentenceSpanSupport.SentenceSpan> sentences,
                                                             RuleEngine.RiskCandidate candidate) {
        if (sentences.isEmpty()) {
            return List.of(withScope(candidate, SCOPE_SENTENCE));
        }

        int pairIndex = intValue(candidate.evidence().get("pairIndex"));
        if (pairIndex < 0 || pairIndex + 1 >= bundle.paragraphs().size()) {
            return List.of(withScope(candidate, SCOPE_SENTENCE));
        }

        BundleAssembler.ParagraphSpan leftParagraph = bundle.paragraphs().get(pairIndex);
        BundleAssembler.ParagraphSpan rightParagraph = bundle.paragraphs().get(pairIndex + 1);
        SentenceSpanSupport.SentenceSpan leftSentence = SentenceSpanSupport.lastOverlap(
                sentences,
                leftParagraph.start(),
                leftParagraph.end()
        );
        SentenceSpanSupport.SentenceSpan rightSentence = SentenceSpanSupport.firstOverlap(
                sentences,
                rightParagraph.start(),
                rightParagraph.end()
        );

        if (rightSentence != null) {
            return List.of(toSentenceCandidate(candidate, rightSentence));
        }
        if (leftSentence != null) {
            return List.of(toSentenceCandidate(candidate, leftSentence));
        }
        return List.of(withScope(candidate, SCOPE_SENTENCE));
    }

    private RuleEngine.RiskCandidate toSentenceCandidate(RuleEngine.RiskCandidate candidate,
                                                         SentenceSpanSupport.SentenceSpan sentence) {
        Map<String, Object> evidence = new LinkedHashMap<>(candidate.evidence());
        evidence.put("scope", SCOPE_SENTENCE);
        return new RuleEngine.RiskCandidate(
                candidate.ruleCode(),
                candidate.rawScore(),
                sentence.start(),
                sentence.end(),
                evidence,
                candidate.suspiciousFrom(),
                candidate.suspiciousTo()
        );
    }

    private RuleEngine.RiskCandidate withScope(RuleEngine.RiskCandidate candidate, String scope) {
        Map<String, Object> evidence = new LinkedHashMap<>(candidate.evidence());
        evidence.put("scope", scope);
        return new RuleEngine.RiskCandidate(
                candidate.ruleCode(),
                candidate.rawScore(),
                candidate.startPos(),
                candidate.endPos(),
                evidence,
                candidate.suspiciousFrom(),
                candidate.suspiciousTo()
        );
    }

    private List<RuleEngine.RiskCandidate> dedupe(List<RuleEngine.RiskCandidate> candidates) {
        Map<String, RuleEngine.RiskCandidate> best = new LinkedHashMap<>();
        for (RuleEngine.RiskCandidate candidate : candidates) {
            String key = keyOf(candidate);
            RuleEngine.RiskCandidate existing = best.get(key);
            if (existing == null || candidate.rawScore() > existing.rawScore()) {
                best.put(key, candidate);
            }
        }
        return new ArrayList<>(best.values());
    }

    private String keyOf(RuleEngine.RiskCandidate candidate) {
        return candidate.ruleCode()
                + ":"
                + resolveScope(candidate.evidence())
                + ":"
                + candidate.startPos()
                + ":"
                + candidate.endPos();
    }

    private String resolveScope(Map<String, Object> evidence) {
        String scope = evidence == null ? "" : String.valueOf(evidence.get("scope"));
        return SCOPE_GLOBAL.equalsIgnoreCase(scope) ? SCOPE_GLOBAL : SCOPE_SENTENCE;
    }

    private int intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value == null) {
            return -1;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (Exception e) {
            return -1;
        }
    }
}
