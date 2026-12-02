#!/usr/bin/env python3
"""Read Excel workbooks locally into review-only JSON. Never writes to database."""
import argparse, hashlib, json, pathlib, datetime, math
def value(v):
    if isinstance(v,(datetime.date,datetime.datetime,datetime.time)): return v.isoformat()
    if isinstance(v,float) and not math.isfinite(v): return None
    return v
def read(path,sheet):
    if path.suffix.lower()=='.xls':
        import xlrd
        w=xlrd.open_workbook(str(path)); s=w.sheet_by_name(sheet)
        for i in range(s.nrows):
            yield [value(s.cell_value(i,j)) for j in range(s.ncols)]
    else:
        import openpyxl
        w=openpyxl.load_workbook(path,read_only=True,data_only=True)
        try:
            for row in w[sheet].iter_rows(values_only=True): yield [value(v) for v in row]
        finally: w.close()
def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('file',type=pathlib.Path);p.add_argument('sheet')
    p.add_argument('kind',choices=['standard_prices','offer_prices','godown_stock','stall_stock','qr_codes'])
    p.add_argument('output',type=pathlib.Path)
    a=p.parse_args()
    rows=[]
    for i,cells in enumerate(read(a.file,a.sheet),1):
        if any(v is not None and v!='' for v in cells): rows.append({'excelRow':i,'cells':cells})
    result={'sourceName':a.file.name+' / '+a.sheet,'sourceSha256':hashlib.sha256(a.file.read_bytes()).hexdigest(),'kind':a.kind,'rows':rows}
    with a.output.open('x',encoding='utf8') as f: json.dump(result,f,ensure_ascii=False,indent=2,allow_nan=False)
    print(f'{len(rows)} nonempty rows extracted; no inventory changed')
if __name__=='__main__': main()
