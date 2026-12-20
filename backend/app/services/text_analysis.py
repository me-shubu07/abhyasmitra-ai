"""Deterministic text analysis used by the study-material pipeline.

These helpers are extractive on purpose: definitions, key points and revision
notes are always grounded in sentences from the uploaded document. The
generative models are only asked to summarise and to phrase questions.
"""

from __future__ import annotations

import math
import random
import re
from dataclasses import dataclass
from typing import Iterable

from ..errors import ProcessingError
from ..utils import normalize_inline, split_sentences, truncate

_WORD_RE = re.compile(r"[A-Za-z][A-Za-z'\-]{2,}|[\u0900-\u097F]{3,}")

_STOPWORDS = {
    "the", "and", "for", "are", "but", "not", "you", "all", "any", "can", "had",
    "her", "was", "one", "our", "out", "day", "get", "has", "him", "his", "how",
    "its", "may", "new", "now", "old", "see", "two", "way", "who", "boy", "did",
    "she", "use", "her", "this", "that", "with", "from", "they", "will", "would",
    "there", "their", "what", "about", "which", "when", "make", "like", "time",
    "just", "know", "take", "into", "your", "some", "them", "than", "then",
    "only", "come", "made", "over", "also", "back", "after", "work", "first",
    "well", "even", "want", "because", "these", "give", "most", "been", "have",
    "were", "said", "each", "much", "more", "very", "such", "here", "where",
    "while", "should", "could", "other", "many", "does", "being", "under",
    "between", "through", "during", "before", "above", "below", "again",
    "further", "once", "both", "few", "own", "same", "too", "s", "t", "don",
    "now", "using", "used", "use", "based", "chapter", "page", "figure",
    "table", "section", "example", "following", "however", "therefore",
    "thus", "hence", "also", "may", "might", "must", "shall", "upon", "within",
    "without", "among", "across", "along", "around", "called", "known", "various",
    "different", "important", "main", "part", "form", "type", "types", "kind",
    "including", "include", "includes", "etc", "eg", "ie", "fig", "eq",
    "throughout", "upward", "downward", "toward", "towards", "inside",
    "outside", "together", "ahead", "behind", "onto", "amongst",
    "है", "हैं", "का", "की", "के", "को", "में", "से", "और", "यह", "वह",
    "एक", "पर", "हो", "था", "थी", "थे", "कर", "लिए", "साथ", "जो", "कि",
    "आहे", "आहेत", "आणि", "या", "ते", "ती", "ला", "मध्ये", "पासून", "एक",
}

_SENTENCE_START_BAD = {
    "this", "that", "these", "those", "it", "they", "he", "she", "we", "i",
    "there", "here", "such", "some", "many", "most", "each", "another", "the",
    "a", "an", "in", "on", "for", "with", "by", "as", "at", "from", "of",
}

_DEFINITION_RE = re.compile(
    r"^(?P<term>[A-Z][A-Za-z0-9'\-]*(?:\s+[A-Za-z0-9'\-]+){0,6})\s+"
    r"(?:is|are|was|were|refers to|refer to|means|is defined as|are defined as|"
    r"is known as|are known as|can be defined as)\s+"
    r"(?P<definition>.{15,320}?)[.!?](?:\s|$)",
    re.UNICODE,
)


@dataclass
class QuestionDraft:
    question: str
    answer_span: str
    answer_sentence: str
    source: str
    marks: int
    score: float


def tokenize(text: str) -> list[str]:
    return [token.lower() for token in _WORD_RE.findall(text or "")]


def keywords(text: str, limit: int = 18) -> list[str]:
    """Frequency-based keyword list with a light bigram boost."""
    tokens = tokenize(text)
    if not tokens:
        return []
    counts: dict[str, int] = {}
    for token in tokens:
        if token in _STOPWORDS or len(token) < 3 or token.isdigit():
            continue
        counts[token] = counts.get(token, 0) + 1

    bigram_counts: dict[str, int] = {}
    for first, second in zip(tokens, tokens[1:]):
        if first in _STOPWORDS or second in _STOPWORDS:
            continue
        if len(first) < 3 or len(second) < 3:
            continue
        bigram = f"{first} {second}"
        bigram_counts[bigram] = bigram_counts.get(bigram, 0) + 1

    scored: list[tuple[float, str]] = []
    for word, count in counts.items():
        scored.append((count * (1.0 + min(len(word), 12) / 24.0), word))
    for bigram, count in bigram_counts.items():
        if count >= 2:
            scored.append((count * 1.8, bigram))

    scored.sort(key=lambda item: (-item[0], item[1]))
    seen_words: set[str] = set()
    result: list[str] = []
    for _score, phrase in scored:
        key = phrase.lower()
        if key in seen_words:
            continue
        if any(key != other and key in other.split() for other in result):
            # Prefer the more specific bigram over its single words.
            result = [other for other in result if key not in other.split()]
        seen_words.add(key)
        result.append(phrase)
        if len(result) >= limit:
            break
    return result


def rank_sentences(text: str, keyword_list: Iterable[str], limit: int = 20) -> list[str]:
    sentences = split_sentences(text)
    if not sentences:
        return []
    keyword_weights = {word.lower(): 1.0 + i * 0.03 for i, word in enumerate(keyword_list)}
    total = max(1, len(sentences))
    scored: list[tuple[float, int, str]] = []
    seen: set[str] = set()
    for index, sentence in enumerate(sentences):
        if len(sentence) < 45 or len(sentence) > 520:
            continue
        fingerprint = _fingerprint(sentence)
        if fingerprint in seen:
            continue
        seen.add(fingerprint)
        tokens = tokenize(sentence)
        if not tokens:
            continue
        score = 0.0
        for token in tokens:
            if token in keyword_weights:
                score += keyword_weights[token]
        unique_ratio = len(set(tokens)) / len(tokens)
        score *= 0.6 + unique_ratio
        score += max(0.0, 1.0 - index / total) * 1.2
        if 90 <= len(sentence) <= 320:
            score += 0.8
        scored.append((score, index, sentence))
    scored.sort(key=lambda item: (-item[0], item[1]))
    return [sentence for _score, _index, sentence in scored[:limit]]


def key_concepts(keyword_list: list[str], limit: int = 8) -> list[str]:
    concepts: list[str] = []
    for word in keyword_list:
        title = " ".join(part.capitalize() for part in word.split())
        if title.lower() in {concept.lower() for concept in concepts}:
            continue
        concepts.append(title)
        if len(concepts) >= limit:
            break
    return concepts


def extract_definitions(text: str, keyword_list: list[str] | None = None, limit: int = 12) -> list[dict]:
    definitions: list[dict] = []
    seen_terms: set[str] = set()
    for sentence in split_sentences(text):
        match = _DEFINITION_RE.match(sentence.strip())
        if not match:
            continue
        term = normalize_inline(match.group("term")).strip(" ,;:-")
        definition = normalize_inline(match.group("definition")).strip(" ,;:-")
        if not term or not definition:
            continue
        lowered = term.lower()
        if lowered in seen_terms or lowered in _STOPWORDS:
            continue
        if len(term.split()) > 7:
            continue
        if lowered.split()[0] in _SENTENCE_START_BAD and len(term.split()) == 1:
            continue
        if not definition[0].isupper() and not definition[0].isdigit():
            definition = definition[0].upper() + definition[1:]
        seen_terms.add(lowered)
        definitions.append({"term": term, "definition": definition + "."})
        if len(definitions) >= limit:
            break
    return definitions


def extract_key_points(text: str, keyword_list: list[str], limit: int = 12) -> list[str]:
    sentences = rank_sentences(text, keyword_list, limit=limit * 2)
    points: list[str] = []
    fingerprints: set[str] = set()
    for sentence in sentences:
        point = truncate(sentence, 260)
        fingerprint = _fingerprint(point)
        if fingerprint in fingerprints:
            continue
        fingerprints.add(fingerprint)
        points.append(point)
        if len(points) >= limit:
            break
    return points


def build_short_notes(
    text: str,
    keyword_list: list[str],
    key_point_list: list[str],
    limit: int = 6,
) -> list[dict]:
    sentences = split_sentences(text)
    notes: list[dict] = []
    used: set[str] = set()
    for keyword in keyword_list:
        if len(notes) >= limit:
            break
        lowered = keyword.lower()
        if lowered in used:
            continue
        related = [
            sentence for sentence in sentences
            if lowered in sentence.lower() and 50 <= len(sentence) <= 360
        ]
        if len(related) < 1:
            continue
        related.sort(key=lambda item: (abs(len(item) - 150), item))
        points = [truncate(item, 230) for item in related[:3]]
        heading = " ".join(part.capitalize() for part in keyword.split())
        notes.append({"heading": heading, "points": points})
        used.add(lowered)
    if not notes and key_point_list:
        notes.append(
            {
                "heading": "Key Takeaways",
                "points": [truncate(point, 230) for point in key_point_list[:4]],
            }
        )
    return notes


def build_quick_revision(key_point_list: list[str], limit: int = 8) -> list[str]:
    revision: list[str] = []
    for point in key_point_list:
        short = truncate(point, 170)
        if short and short not in revision:
            revision.append(short)
        if len(revision) >= limit:
            break
    return revision


def pick_answer_span(sentence: str, keyword_list: list[str]) -> str:
    """Choose a short, coherent phrase to highlight for question generation.

    Spans are always built from whole words. Multi-word keywords are preferred,
    then capitalised named phrases, then a single salient keyword. This keeps T5
    highlights meaningful instead of cutting words in half.
    """
    if not sentence:
        return ""
    words = sentence.split()
    if len(words) < 5:
        return ""

    # 1) Multi-word keyword that appears as a whole phrase.
    for keyword in keyword_list:
        if " " not in keyword or len(keyword) < 5:
            continue
        match = re.search(rf"(?<!\w){re.escape(keyword)}(?!\w)", sentence, re.IGNORECASE)
        if match and match.start() > 0:
            return match.group(0)

    # 2) Capitalised named phrase (not the first word of the sentence).
    for match in re.finditer(
        r"\b([A-Z][A-Za-z0-9'\-]+(?:\s+[A-Z][A-Za-z0-9'\-]+){0,2})\b", sentence
    ):
        span = match.group(1).strip()
        if match.start() <= 1 or len(span) < 4:
            continue
        if span.lower() in _STOPWORDS:
            continue
        if len(span.split()) > 3:
            continue
        return span

    # 3) A single keyword, matched on word boundaries. Prefer longer, concrete
    #    words and avoid verb-like endings and generic words.
    candidates = [
        keyword for keyword in keyword_list
        if " " not in keyword and len(keyword) >= 4 and keyword not in _STOPWORDS
    ]
    candidates.sort(key=lambda word: (-len(word), keyword_list.index(word)))
    for keyword in candidates:
        match = re.search(rf"(?<!\w){re.escape(keyword)}(?!\w)", sentence, re.IGNORECASE)
        if not match:
            continue
        span = match.group(0)
        if span.lower().endswith(("ing", "ed", "ly")):
            continue
        return _extend_span(sentence, match)

    # 4) Last resort: the longest concrete word in the sentence, never a slice.
    for match in re.finditer(r"[A-Za-z\u0900-\u097F][A-Za-z\u0900-\u097F'\-]{3,}", sentence):
        candidate = match.group(0)
        if candidate.lower() not in _STOPWORDS:
            return candidate
    return ""


def _extend_span(sentence: str, match: re.Match[str]) -> str:
    """Grow a single-word match into a short coherent phrase.

    ``"chemical"`` becomes ``"chemical energy"`` and ``"dioxide"`` becomes
    ``"Carbon dioxide"``. This keeps multiple-choice correct answers sensible
    instead of exposing a lone fragment of a larger term.
    """
    start, end = match.span()
    word = match.group(0)

    # Prefer a following modifier noun ("chemical energy", "xylem vessels").
    right = re.match(r"\s+([A-Za-z][A-Za-z'\-]+)", sentence[end:])
    if right:
        following = right.group(1)
        if (
            following[0].islower()
            and len(following) >= 4
            and following.lower() not in _STOPWORDS
            and not following.lower().endswith(("ing", "ed", "ly", "s"))
        ):
            candidate = sentence[start : end + right.end()]
            if len(candidate) <= 60:
                return candidate

    # Otherwise attach a preceding capitalised qualifier ("Carbon dioxide").
    left = re.search(r"([A-Za-z][A-Za-z'\-]+)\s+$", sentence[:start])
    if left:
        preceding = left.group(1)
        if (
            preceding[0].isupper()
            and preceding.lower() not in _STOPWORDS
            and len(preceding) >= 3
        ):
            candidate = sentence[left.start() : end]
            if len(candidate) <= 60:
                return candidate

    return word


def select_question_sentences(
    text: str, keyword_list: list[str], limit: int = 18
) -> list[str]:
    ranked = rank_sentences(text, keyword_list, limit=limit * 2)
    selected: list[str] = []
    for sentence in ranked:
        span = pick_answer_span(sentence, keyword_list)
        if not span:
            continue
        if any(span.lower() in existing.lower() for existing in selected):
            continue
        selected.append(sentence)
        if len(selected) >= limit:
            break
    return selected


def _fingerprint(text: str) -> str:
    words = [word for word in tokenize(text) if word not in _STOPWORDS]
    return " ".join(words[:12])


def assign_marks(sentence: str, rank: int, keyword_list: list[str]) -> int:
    lowered = sentence.lower()
    matched = sum(1 for keyword in keyword_list if keyword in lowered)
    if matched >= 3 or len(sentence) >= 210 or rank < 2:
        return 5
    return 2


def build_mcqs(
    drafts: list[QuestionDraft],
    keyword_list: list[str],
    *,
    seed: str,
    limit: int = 8,
) -> list[dict]:
    rng = random.Random(seed)
    pool: list[str] = []
    for draft in drafts:
        candidate = draft.answer_span.strip()
        if 2 <= len(candidate) <= 70:
            pool.append(candidate)
    for keyword in keyword_list:
        candidate = " ".join(part.capitalize() for part in keyword.split())
        if 2 <= len(candidate) <= 60:
            pool.append(candidate)

    cleaned_pool: list[str] = []
    seen_pool: set[str] = set()
    for item in pool:
        key = item.lower().strip()
        if key in seen_pool:
            continue
        seen_pool.add(key)
        cleaned_pool.append(item)

    mcqs: list[dict] = []
    for draft in drafts:
        correct = draft.answer_span.strip()
        if len(correct) < 2 or len(correct) > 70:
            continue
        distractors = [
            option for option in cleaned_pool
            if option.lower() != correct.lower()
            and not option.lower().startswith(correct.lower())
            and not correct.lower().startswith(option.lower())
        ]
        rng.shuffle(distractors)
        chosen: list[str] = []
        for option in distractors:
            if option.lower() in {item.lower() for item in chosen}:
                continue
            chosen.append(option)
            if len(chosen) == 3:
                break
        if len(chosen) < 3:
            continue
        options = [correct] + chosen
        rng.shuffle(options)
        correct_index = next(
            index for index, option in enumerate(options) if option == correct
        )
        explanation = (
            f'The correct answer is "{correct}". '
            f'This is supported by the document: "{truncate(draft.source, 240)}"'
        )
        mcqs.append(
            {
                "id": f"mcq-{len(mcqs) + 1}",
                "question": draft.question,
                "options": options,
                "correct_index": correct_index,
                "answer": correct,
                "explanation": explanation,
            }
        )
        if len(mcqs) >= limit:
            break
    return mcqs


def split_questions(
    drafts: list[QuestionDraft], *, limit_important: int = 3
) -> dict[str, list[dict]]:
    if not drafts:
        return {"important": [], "two_mark": [], "five_mark": []}
    ranked = sorted(drafts, key=lambda item: (-item.score, item.question))
    important = ranked[:limit_important]
    remaining = ranked[limit_important:]
    two_mark = [draft for draft in remaining if draft.marks == 2]
    five_mark = [draft for draft in remaining if draft.marks == 5]
    if not two_mark and five_mark:
        two_mark = five_mark[: max(1, len(five_mark) // 2)]
        five_mark = five_mark[len(two_mark):]

    def serialise(draft: QuestionDraft) -> dict:
        return {
            "id": f"q-{_stable_id(draft.question)}",
            "question": draft.question,
            "answer": draft.answer_sentence,
            "marks": draft.marks,
            "source": truncate(draft.source, 280),
        }

    return {
        "important": [serialise(draft) for draft in important],
        "two_mark": [serialise(draft) for draft in two_mark],
        "five_mark": [serialise(draft) for draft in five_mark],
    }


def _stable_id(value: str) -> str:
    total = 0
    for index, char in enumerate(value):
        total = (total * 31 + ord(char) + index) % 1_000_000
    return f"{total:06d}"


def require_text(text: str) -> None:
    if len(normalize_inline(text)) < 40:
        raise ProcessingError(
            "The document did not contain enough readable text to build study material.",
            code="EMPTY_DOCUMENT",
        )


def word_count(text: str) -> int:
    return len(tokenize(text))


def reading_minutes(text: str) -> int:
    return max(1, math.ceil(word_count(text) / 200))
