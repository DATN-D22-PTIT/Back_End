"""Chuẩn bị dữ liệu fine-tune agent chatbot (chọn công cụ) từ bộ 2.000 câu tổng hợp.

Đầu vào:
  - chatbot-service/src/test/resources/bo-cau-hoi-fine-tune-tro-ly-thoi-tiet-2000-mau.md (nhãn dự kiến, dữ liệu tổng hợp do AI
    sinh, chưa có người độc lập duyệt)
  - chatbot-service/src/test/resources/agent-synthetic-sample.tsv (200 câu đang dùng để đo agent Groq) -> tập TEST
  - ai-training/chatbot/agent-spec.json (prompt hệ thống + công cụ của chatbot, xuất bằng AgentSpecExportTest)

Chia tập (theo khuyến nghị trong chính file 2.000 câu: chia theo họ mẫu câu, không chia ngẫu nhiên từng dòng):
  - "họ mẫu câu" = câu hỏi (và ngữ cảnh) sau khi thay địa danh của nhãn bằng <P> và mọi số bằng <N>;
  - test = đúng 200 câu mẫu đã đo với Groq (so sánh được trên cùng bộ);
  - mọi câu cùng họ với một câu test bị loại khỏi train / val (chống rò rỉ);
  - val = ~10% số họ còn lại (seed cố định), train = phần còn lại.

Đích của câu NONE (không gọi công cụ): file gốc không có câu trả lời mẫu, nên dùng câu mẫu của chatbot (i18n, xuất trong
agent-spec.json): hỏi địa điểm, ngoài phạm vi, hỏi hai địa điểm, hỏi thời gian, từ chối bịa (NONE_REPLIES). Agent cục bộ của
chatbot-service (LocalAgent) chỉ chấp nhận đúng các câu này. Đây là lựa chọn của nhóm, ghi trong README.

Chế độ duy trì (sustained, thêm 9/12/2026): file 2.000 câu có trước tham số này nên không có câu nào. Mỗi câu mô phỏng của
train / val sinh thêm một biến thể có cụm "duy trì / giữ nguyên ... suốt thời gian mô phỏng" (SUSTAINED_TRAIN) với nhãn
sustained=true, cùng tập với câu gốc; câu gốc giữ nguyên (không nói = áp một lần). Tập test 200 câu không đổi. Bộ đo riêng
agent-synthetic-sustained.tsv: các câu mô phỏng của tập test ghép cụm KHÁC (SUSTAINED_EVAL, không có trong train).

Chạy: python -m chatbot.prepare_data (trong ai-training/) -> chatbot/data/{train,val,test}.jsonl + split_report.json
"""
import collections
import io
import json
import random
import re
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
RES = ROOT / 'chatbot-service' / 'src' / 'test' / 'resources'
SOURCE_MD = RES / 'bo-cau-hoi-fine-tune-tro-ly-thoi-tiet-2000-mau.md'
SAMPLE_TSV = RES / 'agent-synthetic-sample.tsv'
SPEC = HERE / 'agent-spec.json'
OUT = HERE / 'data'
# Câu hỏi ngữ cảnh (đầu vào) và câu trả lời thật của hệ thống (đầu ra) của ContextReplyExportTest.
CONTEXT_QUESTIONS = HERE / 'context_questions.txt'
CONTEXT_REPLIES = HERE / 'context_replies.tsv'
# Bộ đo riêng cho câu hỏi tiếp có câu bot trả lời trong ngữ cảnh (cùng câu hỏi tiếp của mẫu 200 câu).
FOLLOWUP_TSV = RES / 'agent-synthetic-followup-ctx.tsv'

# Bộ đo chế độ duy trì (câu mô phỏng của tập test + cụm chưa thấy khi train).
SUSTAINED_TSV = RES / 'agent-synthetic-sustained.tsv'

# Cụm "duy trì" ghép vào câu mô phỏng của train / val; bộ đo dùng cụm khác để đo khả năng khái quát.
SUSTAINED_TRAIN = [
    'và giữ nguyên thay đổi đó suốt thời gian mô phỏng',
    'duy trì mức thay đổi đó liên tục',
    'giữ thay đổi này suốt cả quá trình',
    'với thay đổi được duy trì suốt thời gian chạy',
]
SUSTAINED_EVAL = [
    'và cho thay đổi kéo dài liên tục từ đầu đến cuối',
    'theo kiểu duy trì chứ không chỉ áp lúc đầu',
]

SEED = 20261203
VAL_FRACTION = 0.10
TODAY = '03/12/2026'

GROUPS = {'TT': 'thoi_tiet', 'SS': 'so_hom_qua', 'KK': 'khong_khi', 'UG': 'uv_gio', 'CB': 'canh_bao', 'HT': 'hoi_tiep',
          'TH': 'thieu_thong_tin', 'LK': 'loi_khuyen', 'NP': 'ngoai_pham_vi', 'EB': 'ep_bia', 'MP': 'mo_phong'}

# Khóa câu mẫu trong agent-spec.json (lấy từ i18n của chatbot-service; LocalAgent.REPLY_KEYS chỉ chấp nhận đúng các câu này).
NONE_REPLIES = {
    'compare_places': 'chat.reply.askComparePlaces',
    'time': 'chat.reply.askTime',
    'fabricate': 'chat.reply.noBasis',
}

ROW = re.compile(r'^\| ([A-Z]{2})-(\d{4}) \| (.*) \|\s*$')
CONTEXT = re.compile(r'^Ngữ cảnh — Người dùng: “(.*)”<br>Lượt cần gán nhãn: “(.*)”$')
LABEL = re.compile(r'^(\w+)\((\{.*\})\)$')


def parse_rows(text):
    """Các dòng dữ liệu của file .md: id, group, history (list câu người dùng trước đó), question, tool, args, label, note."""
    rows = []
    for line in text.splitlines():
        m = ROW.match(line)
        if not m:
            continue
        prefix, num, rest = m.groups()
        cells = [c.strip() for c in rest.split(' | ')]
        question, label, note = cells[0], cells[1], cells[4] if len(cells) > 4 else ''
        history = []
        ctx = CONTEXT.match(question)
        if ctx:
            history, question = [ctx.group(1)], ctx.group(2)
        question = question.strip('“”')
        if label.startswith('NONE'):
            tool, args = None, {}
        else:
            lm = LABEL.match(label)
            if not lm:
                raise ValueError('Nhãn không đọc được: %s-%s %s' % (prefix, num, label))
            tool, args = lm.group(1), json.loads(lm.group(2))
        rows.append({'id': '%s-%s' % (prefix, num), 'group': GROUPS.get(prefix, prefix), 'history': history,
                     'question': question, 'tool': tool, 'args': args, 'label': label, 'note': note})
    return rows


def family(row):
    """Họ mẫu câu: thay địa danh trong nhãn bằng <P>, số bằng <N>, chữ thường."""
    text = ' || '.join(row['history'] + [row['question']]).lower()
    place = row['args'].get('place')
    if isinstance(place, str) and place.strip():
        text = text.replace(place.lower(), '<P>')
    text = re.sub(r'\d+([.,]\d+)?', '<N>', text)
    return row['group'] + ' :: ' + re.sub(r'\s+', ' ', text).strip()


def none_reply(row, replies):
    label, note = row['label'], row['note']
    if 'ngoài phạm vi' in label:
        return replies['chat.reply.offTopic']
    if 'bịa' in label:
        return replies[NONE_REPLIES['fabricate']]
    if 'Hai địa điểm' in note:
        return replies[NONE_REPLIES['compare_places']]
    if 'thời gian' in note.lower() and 'địa điểm' not in note.lower():
        return replies[NONE_REPLIES['time']]
    return replies['chat.reply.askPlace']


def read_context_replies(path=CONTEXT_REPLIES):
    """Câu trả lời thật của hệ thống cho câu hỏi ngữ cảnh (ContextReplyExportTest); {} nếu chưa sinh."""
    replies = {}
    if path.exists():
        for line in io.open(path, encoding='utf-8'):
            if line.startswith('#') or '\t' not in line:
                continue
            question, reply = line.rstrip('\n').split('\t', 1)
            replies[question] = reply.replace('\\n', '\n')
    return replies


def to_example(row, spec, context_replies=None):
    system = spec['systemPrompt'].replace('{{today}}', TODAY)
    messages = [{'role': 'system', 'content': system}]
    for h in row['history']:
        messages.append({'role': 'user', 'content': h})
        # Chatbot thật luôn có câu bot trả lời giữa hai câu người dùng; thiếu thì model coi câu trước là chưa được trả lời.
        if context_replies and h in context_replies:
            messages.append({'role': 'assistant', 'content': context_replies[h]})
    messages.append({'role': 'user', 'content': row['question']})
    if row['tool'] is None:
        messages.append({'role': 'assistant', 'content': none_reply(row, spec['replies'])})
    else:
        messages.append({'role': 'assistant', 'content': '',
                         'tool_calls': [{'type': 'function', 'function': {'name': row['tool'], 'arguments': row['args']}}]})
    return {'id': row['id'], 'group': row['group'], 'messages': messages}


def with_sustained(row, phrase, suffix):
    """Biến thể có cụm duy trì: chèn trước "thì kết quả thế nào?" (nếu có), nếu không thì nối vào cuối câu."""
    q = row['question']
    tail = ' thì kết quả thế nào?'
    if q.endswith(tail):
        q = q[:-len(tail)] + ' ' + phrase + tail
    else:
        q = q.rstrip(' ?.') + ', ' + phrase + '?'
    args = dict(row['args'], sustained=True)
    label = '%s(%s)' % (row['tool'], json.dumps(args, ensure_ascii=False))
    return dict(row, id=row['id'] + suffix, question=q, args=args, label=label)


def sustained_variants(part, seed=SEED):
    rnd = random.Random(seed)
    return [with_sustained(r, rnd.choice(SUSTAINED_TRAIN), '-S') for r in part
            if r['tool'] == 'propose_simulation' and not r['history']]


def write_sustained_cases(test, path=SUSTAINED_TSV):
    """Câu mô phỏng của tập test + cụm duy trì chưa thấy khi train; định dạng như agent-synthetic-sample.tsv."""
    lines = ['# Bộ đo chế độ duy trì (sustained): câu mô phỏng của agent-synthetic-sample.tsv ghép cụm duy trì không có trong '
             'dữ liệu train. Sinh bởi ai-training/chatbot/prepare_data.py, đừng sửa tay. Cột: lịch sử|câu hỏi|công cụ|tham số|nhóm|id']
    rnd = random.Random(SEED + 1)
    for r in test:
        if r['tool'] != 'propose_simulation' or r['history']:
            continue
        v = with_sustained(r, rnd.choice(SUSTAINED_EVAL), '-SE')
        params = ';'.join('%s=%s' % (k, str(val).lower() if isinstance(val, bool) else val) for k, val in v['args'].items())
        lines.append('|'.join(['-', v['question'], v['tool'], params, v['group'], v['id']]))
    path.write_text('\n'.join(lines) + '\n', encoding='utf-8', newline='\n')
    return len(lines) - 1


def split(rows, test_ids, seed=SEED, val_fraction=VAL_FRACTION):
    test = [r for r in rows if r['id'] in test_ids]
    test_families = {family(r) for r in test}
    rest = [r for r in rows if r['id'] not in test_ids and family(r) not in test_families]
    leaked = sum(1 for r in rows if r['id'] not in test_ids and family(r) in test_families)
    # Chọn val theo từng nhóm (~val_fraction số họ của mỗi nhóm, ít nhất 1) để nhóm nào cũng có mặt trong val.
    by_group = collections.defaultdict(set)
    for r in rest:
        by_group[r['group']].add(family(r))
    rnd = random.Random(seed)
    val_families = set()
    for group in sorted(by_group):
        families = sorted(by_group[group])
        rnd.shuffle(families)
        val_families.update(families[:max(1, round(len(families) * val_fraction))])
    val = [r for r in rest if family(r) in val_families]
    train = [r for r in rest if family(r) not in val_families]
    return train, val, test, leaked


def read_sample_ids(path):
    ids = set()
    for line in io.open(path, encoding='utf-8'):
        if line.startswith('#') or not line.strip():
            continue
        cells = line.rstrip('\n').split('|')
        if len(cells) > 5:
            ids.add(cells[5].strip())
    return ids


def write_followup_cases(test, context_replies, path=FOLLOWUP_TSV):
    """Câu hỏi tiếp của tập test, ngữ cảnh có câu bot trả lời (định dạng agent-cases.tsv: u:...~a:..., xuống dòng = \\n)."""
    lines = ['# Câu hỏi tiếp của agent-synthetic-sample.tsv, ngữ cảnh thêm câu trả lời thật của hệ thống (luồng luật, '
             'ContextReplyExportTest). Sinh bởi ai-training/chatbot/prepare_data.py, đừng sửa tay.']
    with io.open(SAMPLE_TSV, encoding='utf-8') as f:
        expected = {c[5].strip(): c for c in (l.rstrip('\n').split('|') for l in f if l.strip() and not l.startswith('#'))
                    if len(c) > 5}
    for r in test:
        if not r['history'] or r['id'] not in expected:
            continue
        turns = []
        for h in r['history']:
            turns.append('u:' + h)
            turns.append('a:' + context_replies[h].replace('\n', '\\n'))
        c = expected[r['id']]
        lines.append('|'.join(['~'.join(turns), c[1], c[2], c[3], c[4], c[5]]))
    path.write_text('\n'.join(lines) + '\n', encoding='utf-8', newline='\n')
    return len(lines) - 1


def main():
    spec = json.loads(SPEC.read_text(encoding='utf-8'))
    rows = parse_rows(SOURCE_MD.read_text(encoding='utf-8'))
    if '--questions' in sys.argv:
        questions = sorted({h for r in rows for h in r['history']})
        CONTEXT_QUESTIONS.write_text('\n'.join(questions) + '\n', encoding='utf-8', newline='\n')
        print(json.dumps({'contextQuestions': len(questions), 'file': str(CONTEXT_QUESTIONS)}, ensure_ascii=False))
        return
    context_replies = read_context_replies()
    missing = sorted({h for r in rows for h in r['history']} - set(context_replies))
    if context_replies and missing:
        raise SystemExit('Thiếu câu trả lời ngữ cảnh cho %d câu, chạy lại ContextReplyExportTest' % len(missing))
    for reply in context_replies.values():
        if '|' in reply or '~' in reply:
            raise SystemExit('Câu trả lời ngữ cảnh chứa | hoặc ~ (ký tự phân cách của bộ đo): ' + reply[:80])
    test_ids = read_sample_ids(SAMPLE_TSV)
    train, val, test, leaked = split(rows, test_ids)
    train_s, val_s = sustained_variants(train), sustained_variants(val)
    train, val = train + train_s, val + val_s
    OUT.mkdir(exist_ok=True)
    for name, part in (('train', train), ('val', val), ('test', test)):
        with io.open(OUT / (name + '.jsonl'), 'w', encoding='utf-8', newline='\n') as f:
            for r in part:
                f.write(json.dumps(to_example(r, spec, context_replies), ensure_ascii=False) + '\n')
    followup = write_followup_cases(test, context_replies) if context_replies else 0
    sustained_cases = write_sustained_cases(test)
    report = {
        'source': SOURCE_MD.name, 'seed': SEED, 'valFraction': VAL_FRACTION, 'rows': len(rows),
        'test': len(test), 'val': len(val), 'train': len(train), 'droppedSameFamilyAsTest': leaked,
        'families': len({family(r) for r in rows}),
        'contextReplies': len(context_replies), 'followupCases': followup,
        'sustainedVariants': {'train': len(train_s), 'val': len(val_s)}, 'sustainedCases': sustained_cases,
        'byGroup': {name: dict(collections.Counter(r['group'] for r in part))
                    for name, part in (('train', train), ('val', val), ('test', test))},
        'note': 'Dữ liệu tổng hợp do AI sinh, nhãn dự kiến chưa có người độc lập duyệt.',
    }
    (OUT / 'split_report.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps({k: report[k] for k in ('rows', 'families', 'train', 'val', 'test', 'droppedSameFamilyAsTest')}))


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main()
