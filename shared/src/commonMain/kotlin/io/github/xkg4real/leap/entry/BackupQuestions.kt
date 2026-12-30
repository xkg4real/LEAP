package io.github.xkg4real.leap.entry

/**
 * 백업 파일을 만들 때 차례로 물을 것. 비밀번호는 넘기지 않는다. [shortest]는 비밀번호의 가장 짧은 글자 수이고 [chosen]은 그만큼 적었는지다.
 * [matches]는 두 번 적은 것이 같은지, [differs]는 다시 적는 글이 벌써 앞의 것과 다른지다.
 */
fun backupQuestions(shortest: Int, chosen: Boolean, matches: Boolean, differs: Boolean) = listOf(
    FormQuestion("password", "파일을 열 비밀번호를 정해 주세요", "비밀번호", "정했어요".takeIf { chosen }, ready = chosen, action = STEP_NEXT, typing = true,
        hint = "${shortest}자 이상이에요. 잊으면 아무도 되찾아 줄 수 없으니 따로 적어 두세요.", placeholder = "${shortest}자 이상"),
    // 맞는지 확인만 하는 질문이라 답한 줄로 남기지 않는다. 비밀번호를 고치면 다시 묻는다.
    FormQuestion("again", "비밀번호를\n한 번 더 적어 주세요", "한 번 더", ready = matches, action = STEP_NEXT, typing = true,
        problem = "앞에 적은 비밀번호와 달라요.".takeIf { differs }, hint = "잘못 적은 채로 잠그지 않게 확인해요.", placeholder = "같은 비밀번호", listed = false),
)
