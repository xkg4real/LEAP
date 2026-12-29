"""0단계. 공개 모델을 받는다. 앱에는 들어가지 않고, 새 문장을 만들고(KcBERT) 이름표를 붙이는(KcELECTRA) 데만 쓴다."""
import os,urllib.request; from common import HF
M={ # 폴더: (이름, 커밋, 파일들, 라이선스)
 'kcb':('beomi/KcELECTRA-base','681201a097b8120e6dd2a2e63a3e13d338736f88',['config.json','tokenizer.json','tokenizer_config.json','model.safetensors'],'MIT'),
 'kcbert':('beomi/kcbert-base','0f2f3f8ce58a3e2dab3f4c9f547cbb612061c2ed',['config.json','vocab.txt','tokenizer_config.json','model.safetensors'],'Apache-2.0')}
def main(only=None):
    for d,(name,rev,files,lic) in M.items():
        os.makedirs(os.path.join(HF,d),exist_ok=True)
        for f in files:
            p=os.path.join(HF,d,f)
            if os.path.exists(p) or only and f not in only: continue
            urllib.request.urlretrieve(f'https://huggingface.co/{name}/resolve/{rev}/{f}',p+'.part'); os.replace(p+'.part',p); print(name,lic,f,os.path.getsize(p),flush=True)
if __name__=='__main__': main()
