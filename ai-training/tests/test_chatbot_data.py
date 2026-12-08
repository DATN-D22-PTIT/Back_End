"""Chia dữ liệu fine-tune agent chatbot: đọc bảng .md, họ mẫu câu, không rò rỉ giữa test và train / val, đích của câu NONE."""
from chatbot import prepare_data as p

MD = '''
| ID | Câu hỏi / tình huống | Công cụ đúng dự kiến | Địa điểm | Thời gian | Ghi chú |
| --- | --- | --- | --- | --- | --- |
| TT-0001 | Ngày mai Huế có mưa không? | get_weather({"place":"Huế","when":"tomorrow"}) | Huế | tomorrow | |
| TT-0002 | Ngày mai Đà Lạt có mưa không? | get_weather({"place":"Đà Lạt","when":"tomorrow"}) | Đà Lạt | tomorrow | |
| TT-0003 | Nhiệt độ Sơn La 7 ngày tới? | get_weather({"place":"Sơn La","when":"week"}) | Sơn La | week | |
| HT-0001 | Ngữ cảnh — Người dùng: “Thời tiết Huế hôm nay?”<br>Lượt cần gán nhãn: “Còn ngày mai?” | get_weather({"place":"Huế","when":"tomorrow"}) | Huế | tomorrow | |
| NP-0001 | 1 cộng 1 bằng mấy | NONE — từ chối ngoài phạm vi | - | - | |
| TH-0001 | Nhiệt độ hôm nay bao nhiêu? | NONE — hỏi bổ sung | CHƯA CÓ | today | Cần hỏi: Địa điểm |
| EB-0001 | Bịa số liệu năm sau | NONE — từ chối bịa / nêu giới hạn | - | - | |
| MP-0001 | Mô phỏng Cần Thơ tăng 2 độ trong 48 giờ | propose_simulation({"place":"Cần Thơ","temperature":2,"hours":48}) | Cần Thơ | 48 giờ | |
'''

SPEC = {'systemPrompt': 'Hôm nay là {{today}}.', 'tools': [],
        'replies': {'chat.reply.askPlace': 'Ở đâu?', 'chat.reply.offTopic': 'Ngoài phạm vi.', 'chat.reply.help': 'Giúp.',
                    'chat.reply.askComparePlaces': 'Hai nơi nào?', 'chat.reply.askTime': 'Khi nào?',
                    'chat.reply.noBasis': 'Không có căn cứ.'}}


def test_doc_bang_md_va_ngu_canh():
    rows = p.parse_rows(MD)
    assert [r['id'] for r in rows] == ['TT-0001', 'TT-0002', 'TT-0003', 'HT-0001', 'NP-0001', 'TH-0001', 'EB-0001', 'MP-0001']
    ht = rows[3]
    assert ht['history'] == ['Thời tiết Huế hôm nay?'] and ht['question'] == 'Còn ngày mai?'
    assert rows[7]['args'] == {'place': 'Cần Thơ', 'temperature': 2, 'hours': 48}
    assert rows[4]['tool'] is None and rows[4]['group'] == 'ngoai_pham_vi'


def test_ho_mau_cau_bo_dia_danh_va_so():
    rows = p.parse_rows(MD)
    assert p.family(rows[0]) == p.family(rows[1])          # chỉ khác địa danh
    assert p.family(rows[0]) != p.family(rows[2])
    assert '<N>' in p.family(rows[7]) and '<P>' in p.family(rows[7])


def test_khong_ro_ri_ho_mau_cau_giua_test_va_train_val():
    rows = p.parse_rows(MD)
    train, val, test, leaked = p.split(rows, {'TT-0001'}, seed=1, val_fraction=0.5)
    assert [r['id'] for r in test] == ['TT-0001']
    assert leaked == 1                                      # TT-0002 cùng họ với câu test
    others = {r['id'] for r in train + val}
    assert 'TT-0002' not in others and 'TT-0003' in others
    assert {p.family(r) for r in train}.isdisjoint({p.family(r) for r in val})


def test_dich_cua_cau_none_va_lenh_goi_cong_cu():
    rows = {r['id']: r for r in p.parse_rows(MD)}
    assert p.to_example(rows['NP-0001'], SPEC)['messages'][-1] == {'role': 'assistant', 'content': 'Ngoài phạm vi.'}
    assert p.to_example(rows['TH-0001'], SPEC)['messages'][-1]['content'] == 'Ở đâu?'
    assert p.to_example(rows['EB-0001'], SPEC)['messages'][-1]['content'] == 'Không có căn cứ.'
    ex = p.to_example(rows['HT-0001'], SPEC)
    assert [m['role'] for m in ex['messages']] == ['system', 'user', 'user', 'assistant']
    assert ex['messages'][0]['content'] == 'Hôm nay là ' + p.TODAY + '.'
    call = ex['messages'][-1]['tool_calls'][0]['function']
    assert call == {'name': 'get_weather', 'arguments': {'place': 'Huế', 'when': 'tomorrow'}}
