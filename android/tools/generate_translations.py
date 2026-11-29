"""Regenerate Android string resources and the canonical helper-message bridge.
Run with Python 3 from any directory after editing android/translations.json.
Normal APK builds use the checked-in generated files and do not require Python.
"""
from pathlib import Path
import json
import xml.etree.ElementTree as ET

root=Path(__file__).resolve().parents[1]
rows=json.loads((root/'translations.json').read_text(encoding='utf-8'))
assert len({r['key'] for r in rows})==len(rows)
assert len({r['zh'] for r in rows})==len(rows)
for language,folder in [('zh','values'),('en','values-en')]:
    resources=ET.Element('resources')
    for row in rows:
        assert row['zh'] and row['en'],row['key']
        value=row[language].replace('\\','\\\\').replace("'","\\'").replace('"','\\"').replace('\n','\\n')
        ET.SubElement(resources,'string',{'name':row['key'],'formatted':'false'}).text='"'+value+'"'
    ET.indent(resources)
    ET.ElementTree(resources).write(root/'res'/folder/'strings.xml',encoding='utf-8',xml_declaration=True)
lines=['package cn.haiyu.powerwallet;','import java.util.*;','/** Canonical helper messages stay language-neutral on the wire; only presentation is translated. */','final class TranslationKeys {','    static final Map<String,Integer> IDS=new LinkedHashMap<>();','    static {']
for row in sorted(rows,key=lambda r:len(r['zh']),reverse=True):
    lines.append('        IDS.put('+json.dumps(row['zh'],ensure_ascii=False)+',R.string.'+row['key']+');')
lines+=['    }','}']
(root/'src/cn/haiyu/powerwallet/TranslationKeys.java').write_text('\n'.join(lines)+'\n',encoding='utf-8')
print(f'{len(rows)} entries generated in both languages')
