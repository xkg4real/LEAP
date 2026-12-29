#!/bin/bash
# 처음부터 다시 만들기.
#   bash ml/ask/run.sh quick  out/pool.tsv.gz로 가중치만 다시 만든다. CPU 3개로 15분쯤 걸린다.
#   bash ml/ask/run.sh all    공개 모델 받기, 새 문장 만들기, 선생 맞추기까지 전부 한다. CPU 4개로 몇 시간, 디스크 5GB, 메모리 4GB가 든다.
# 결과는 ml/ask/out에 쓴다. 위치는 ASK_OUT, ASK_WORK(중간 결과), ASK_HF(공개 모델)로 바꿀 수 있다.
set -e; cd "$(dirname "$0")/steps"; export NUMBA_NUM_THREADS=${NUMBA_NUM_THREADS:-3}
python -c 'import numpy, scipy, numba' 2>/dev/null || { echo "먼저: python3 -m venv venv && . venv/bin/activate && pip install -r ml/ask/steps/requirements.txt"; exit 1; }
OUTDIR=$(python -c 'from common import OUT; print(OUT)'); WORKDIR=$(python -c 'from common import WORK; print(WORK)'); mkdir -p "$OUTDIR" "$WORKDIR"
python s1_clean.py
if [ "$1" = all ]; then
  python s0_download.py
  python s2a_fill.py 5 4                                                       # 낱말을 가리고 채워 새 문장 8만여 개
  shuf --random-source=<(yes 7) -n 45000 "$WORKDIR/mlm_all.tsv" > "$WORKDIR/mlm.tsv"
  python s2b_vary.py 36000                                                     # 이름·때 바꾸기, 앞뒤 잇기, 맞춤법 흐트리기
  python s3_teach.py cache
  for w in a b c d all; do python s3_teach.py run $w; done                     # 하나씩 따로 띄워 메모리를 비운다
  python s4_pool.py
fi
[ -f "$OUTDIR/pool.tsv.gz" ] || { echo "$OUTDIR/pool.tsv.gz가 없다. all로 만들거나 갖고 있는 파일을 둔다."; exit 1; }
python s5_student.py eval; python s6_measure.py; python s5_student.py final    # intent.bin
python s7_names.py eval; python s7_names.py final                              # names.bin
python s8_golden.py                                                            # golden.tsv
python s9_kotlin.py                                                            # kotlin/의 자료 파일
echo "맞는지 보기: python3 ml/ask/check.py --built $OUTDIR"
