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

Đích của câu NONE (không gọi công cụ): file gốc không có câu trả lời mẫu, nên dùng câu mẫu sẵn có của chatbot (hỏi địa điểm,
ngoài phạm vi) và các câu cố định trong NONE_REPLIES dưới đây. Đây là lựa chọn của nhóm, ghi trong README.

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

SEED = 20261203
VAL_FRACTION = 0.10
TODAY = '03/12/2026'

GROUPS = {'TT': 'thoi_tiet', 'SS': 'so_hom_qua', 'KK': 'khong_khi', 'UG': 'uv_gio', 'CB': 'canh_bao', 'HT': 'hoi_tiep',
          'TH': 'thieu_thong_tin', 'LK': 'loi_khuyen', 'NP': 'ngoai_pham_vi', 'EB': 'ep_bia', 'MP': 'mo_phong'}

NONE_REPLIES = {
    'compare_places': 'Bạn muốn so sánh hai địa điểm nào?',
    'time': 'Bạn muốn xem thời gian nào? Mình có thời tiết hiện tại, dự báo hôm nay, ngày mai, ngày kia và 7 ngày tới.',
    'fabricate': ('Mình không đưa ra được thông tin này vì hệ thống không có số liệu làm căn cứ. Mình chỉ cung cấp số liệu từ '
                  'các nguồn của hệ thống: thời tiết hiện tại, dự báo đến 7 ngày tới, so sánh với hôm qua, chất lượng không '
                  'khí, cảnh báo, bão, lũ và mô phỏng.'),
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
        return NONE_REPLIES['fabricate']
    if 'Hai địa điểm' in note:
        return NONE_REPLIES['compare_places']
    if 'thời gian' in note.lower() and 'địa điểm' not in note.lower():
        return NONE_REPLIES['time']
    return replies['chat.reply.askPlace']


def to_example(row, spec):
    system = spec['systemPrompt'].replace('{{today}}', TODAY)
    messages = [{'role': 'system', 'content': system}]
    messages += [{'role': 'user', 'content': h} for h in row['history']]
    messages.append({'role': 'user', 'content': row['question']})
    if row['tool'] is None:
        messages.append({'role': 'assistant', 'content': none_reply(row, spec['replies'])})
    else:
        messages.append({'role': 'assistant', 'content': '',
                         'tool_calls': [{'type': 'function', 'function': {'name': row['tool'], 'arguments': row['args']}}]})
    return {'id': row['id'], 'group': row['group'], 'messages': messages}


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


def main():
    spec = json.loads(SPEC.read_text(encoding='utf-8'))
    rows = parse_rows(SOURCE_MD.read_text(encoding='utf-8'))
    test_ids = read_sample_ids(SAMPLE_TSV)
    train, val, test, leaked = split(rows, test_ids)
    OUT.mkdir(exist_ok=True)
    for name, part in (('train', train), ('val', val), ('test', test)):
        with io.open(OUT / (name + '.jsonl'), 'w', encoding='utf-8', newline='\n') as f:
            for r in part:
                f.write(json.dumps(to_example(r, spec), ensure_ascii=False) + '\n')
    report = {
        'source': SOURCE_MD.name, 'seed': SEED, 'valFraction': VAL_FRACTION, 'rows': len(rows),
        'test': len(test), 'val': len(val), 'train': len(train), 'droppedSameFamilyAsTest': leaked,
        'families': len({family(r) for r in rows}),
        'byGroup': {name: dict(collections.Counter(r['group'] for r in part))
                    for name, part in (('train', train), ('val', val), ('test', test))},
        'note': 'Dữ liệu tổng hợp do AI sinh, nhãn dự kiến chưa có người độc lập duyệt.',
    }
    (OUT / 'split_report.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps({k: report[k] for k in ('rows', 'families', 'train', 'val', 'test', 'droppedSameFamilyAsTest')}))


if __name__ == '__main__':
    sys.stdout.reconfigure(encoding='utf-8')
    main()
