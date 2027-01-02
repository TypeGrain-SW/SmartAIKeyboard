# The counting of wrong words for air_check.ps1 (#1221), the same for every keyboard; tested by air_count_test.ps1.
# Letter case, punctuation, Hebrew points and ё/е do not count. A number written in digits on one side equals the
# same number said in words on the other (English, Russian, Hebrew); words against words are compared as words.

$numberWords = [Collections.Generic.Dictionary[string, long]]::new([StringComparer]::Ordinal)
function Add-Numbers([string]$list) {
    foreach ($pair in $list -split '\s+' | Where-Object { $_ }) {
        $word, $value = $pair -split '='
        # as Get-Words leaves them: lower case, no marks but the one of й
        $numberWords[$word] = [long]$value
    }
}
# English, with the ordinals: "20th" is "twentieth".
Add-Numbers 'zero=0 one=1 two=2 three=3 four=4 five=5 six=6 seven=7 eight=8 nine=9 ten=10 eleven=11 twelve=12
    thirteen=13 fourteen=14 fifteen=15 sixteen=16 seventeen=17 eighteen=18 nineteen=19 twenty=20 thirty=30 forty=40
    fifty=50 sixty=60 seventy=70 eighty=80 ninety=90 hundred=100 thousand=1000 million=1000000 billion=1000000000
    first=1 second=2 third=3 fourth=4 fifth=5 sixth=6 seventh=7 eighth=8 ninth=9 tenth=10 eleventh=11 twelfth=12
    thirteenth=13 fourteenth=14 fifteenth=15 sixteenth=16 seventeenth=17 eighteenth=18 nineteenth=19 twentieth=20
    thirtieth=30 fortieth=40 fiftieth=50 sixtieth=60 seventieth=70 eightieth=80 ninetieth=90 hundredth=100'
# Russian cardinals in the forms that are read aloud.
Add-Numbers 'ноль=0 нуль=0 один=1 одна=1 одно=1 одного=1 одной=1 одну=1 одним=1 два=2 две=2 двух=2 двум=2 двумя=2
    три=3 трех=3 трем=3 тремя=3 четыре=4 четырех=4 четырем=4 пять=5 пяти=5 шесть=6 шести=6 семь=7 семи=7 восемь=8
    восьми=8 девять=9 девяти=9 десять=10 десяти=10 одиннадцать=11 одиннадцати=11 двенадцать=12 двенадцати=12
    тринадцать=13 тринадцати=13 четырнадцать=14 четырнадцати=14 пятнадцать=15 пятнадцати=15 шестнадцать=16
    шестнадцати=16 семнадцать=17 семнадцати=17 восемнадцать=18 восемнадцати=18 девятнадцать=19 девятнадцати=19
    двадцать=20 двадцати=20 тридцать=30 тридцати=30 сорок=40 сорока=40 пятьдесят=50 пятидесяти=50 шестьдесят=60
    шестидесяти=60 семьдесят=70 семидесяти=70 восемьдесят=80 восьмидесяти=80 девяносто=90 девяноста=90 сто=100
    ста=100 двести=200 двухсот=200 триста=300 трехсот=300 четыреста=400 четырехсот=400 пятьсот=500 пятисот=500
    шестьсот=600 шестисот=600 семьсот=700 семисот=700 восемьсот=800 восьмисот=800 девятьсот=900 девятисот=900
    тысяча=1000 тысячи=1000 тысяч=1000 тысячу=1000 тысячей=1000 миллион=1000000 миллиона=1000000
    миллионов=1000000 миллиард=1000000000 миллиарда=1000000000 миллиардов=1000000000'
# Russian ordinals: every ending of each stem.
foreach ($stem in 'перв=1 втор=2 четверт=4 пят=5 шест=6 седьм=7 восьм=8 девят=9 десят=10 одиннадцат=11 двенадцат=12
        тринадцат=13 четырнадцат=14 пятнадцат=15 шестнадцат=16 семнадцат=17 восемнадцат=18 девятнадцат=19
        двадцат=20 тридцат=30 сороков=40 пятидесят=50 шестидесят=60 семидесят=70 восьмидесят=80 девяност=90 сот=100' -split '\s+') {
    $s, $value = $stem -split '='
    foreach ($end in 'ый', 'ой', 'ий', 'ая', 'ое', 'ого', 'ому', 'ым', 'ом', 'ую', 'ые', 'ых', 'ыми') { $numberWords["$s$end"] = [long]$value }
}
foreach ($w in 'третий', 'третья', 'третье', 'третьего', 'третьему', 'третьим', 'третьем', 'третьей', 'третью', 'третьи', 'третьих') { $numberWords[$w] = 3 }
# Hebrew, both genders.
Add-Numbers 'אפס=0 אחד=1 אחת=1 שניים=2 שתיים=2 שני=2 שתי=2 שנים=2 שתים=2 שלוש=3 שלושה=3 שלושת=3 ארבע=4 ארבעה=4
    ארבעת=4 חמש=5 חמישה=5 חמשת=5 שש=6 שישה=6 ששה=6 ששת=6 שבע=7 שבעה=7 שבעת=7 שמונה=8 שמונת=8 תשע=9 תשעה=9 תשעת=9
    עשר=10 עשרה=10 עשרת=10 עשרים=20 שלושים=30 ארבעים=40 חמישים=50 שישים=60 ששים=60 שבעים=70 שמונים=80 תשעים=90
    מאה=100 מאתיים=200 מאות=100 אלף=1000 אלפיים=2000 אלפים=1000 מיליון=1000000 מיליארד=1000000000'

# Hebrew writes "and", "in", "the" and the like as one word with the number.
$prefixes = 'ו', 'ב', 'ה', 'ל', 'מ', 'ש', 'כ'

function Get-Words([string]$text) {
    $t = $text.ToLowerInvariant().Normalize([Text.NormalizationForm]::FormKD)
    $t = [regex]::Replace($t, '(?!\u0306)\p{Mn}', '').Normalize([Text.NormalizationForm]::FormC)
    # 2,000 and 2 000 are one number.
    $t = [regex]::Replace($t, '(?<=\d)[,\u0020\u00A0\u202F](?=\d{3}(?!\d))', '')
    # An ordinal's or a decade's ending on digits: 20th, 1990s, 20-м, 1990-х.
    $t = [regex]::Replace($t, '(?<=\d)(st|nd|rd|th|s)(?![\p{L}\p{N}])', '')
    $t = [regex]::Replace($t, '(?<=\d)-?(й|я|е|го|му|м|х|ми|ю)(?![\p{L}\p{N}])', '')
    # Letters stuck to digits are their own word: ב2008.
    $t = [regex]::Replace($t, '(?<=\p{L})(?=\d)', ' ')
    $t = [regex]::Replace($t, '(?<=[\p{L}\p{N}])[\u0027\u2019\u0060\u05F3\u05F4\u0022\u201C\u201D](?=[\p{L}\p{N}])', '')
    @([regex]::Split($t, '[^\p{L}\p{N}]+') | Where-Object { $_ })
}

# A number word's value, and the Hebrew letters written before it; null for any other word.
function Get-Number([string]$word) {
    if ($numberWords.ContainsKey($word)) { return @{ Value = $numberWords[$word]; Prefix = '' } }
    for ($cut = 1; $cut -le 2 -and $cut -lt $word.Length - 1; $cut++) {
        if ($word.Substring($cut - 1, 1) -cnotin $prefixes) { break }
        $rest = $word.Substring($cut)
        if ($rest -match '^[\u05d0-\u05ea]' -and $numberWords.ContainsKey($rest)) {
            return @{ Value = $numberWords[$rest]; Prefix = $word.Substring(0, $cut) }
        }
    }
}

# Every number that a run of words starting at $from may be: its value, where it ends and the letters before it.
function Get-Spoken([string[]]$words, [int]$from) {
    $at = $from
    $lead = ''
    # "a hundred"
    if ($words[$at] -cin 'a', 'an' -and $at + 1 -lt $words.Count -and $words[$at + 1] -cin 'hundred', 'thousand', 'million', 'billion') { $at++ }
    $total = [long]0; $part = [long]0; $first = $true
    while ($at -lt $words.Count) {
        $word = $words[$at]
        if (-not $first -and $word -ceq 'and' -and $at + 1 -lt $words.Count -and $numberWords.ContainsKey($words[$at + 1])) { $at++; continue }
        $n = Get-Number $word
        if (-not $n) { break }
        $v = $n.Value
        if ($first) { $lead = $n.Prefix -creplace '^ו', '' }
        elseif ($n.Prefix -and $n.Prefix -cne 'ו') { break }
        if ($v -ge 1000) {
            $total += [Math]::Max($part, 1) * $v; $part = 0
        } elseif ($word -cmatch 'hundred|מאות$') {
            $part = [Math]::Max($part, 1) * 100
        } elseif ($v -eq 10 -and $word -cmatch '^עשרה?$' -and $part % 10 -gt 0 -and $part % 100 -lt 10) {
            $part += 10 # שלוש עשרה
        } else {
            $room = if ($v -ge 100) { 1000 } elseif ($v -ge 10) { 100 } else { 10 }
            if (-not $first -and $part % $room -ne 0) {
                # "nineteen ninety" is a year; anything else that does not add up begins another number.
                if ($total -eq 0 -and $part -ge 10 -and $part -le 20 -and $v -ge 10 -and $v -lt 100 -and $word -cmatch '^[a-z]') { $part = $part * 100 + $v }
                else { break }
            } else { $part += $v }
        }
        $first = $false
        $at++
        @{ Value = $total + $part; End = $at; Prefix = $lead }
    }
}

function Test-HasNumber([string]$text) {
    foreach ($w in Get-Words $text) {
        if ($w -match '\d') { return $true }
        $n = Get-Number $w
        # "one" alone is an article more often than a number.
        if ($n -and $n.Value -ne 1) { return $true }
    }
    $false
}

# Word error count: the edit distance over words, where digits and the words for the same number cost nothing.
function Get-Wrong([string]$right, [string]$said) {
    $a = @(Get-Words $right); $b = @(Get-Words $said)
    $cost = [int[, ]]::new($a.Count + 1, $b.Count + 1)
    for ($i = 0; $i -le $a.Count; $i++) { for ($j = 0; $j -le $b.Count; $j++) { $cost[$i, $j] = [int]::MaxValue } }
    $cost[0, 0] = 0

    # The stretches of one side that stand for a number written in digits on the other side.
    $matches_ = {
        param($digits, $words)
        for ($w = 0; $w -lt $words.Count; $w++) {
            foreach ($run in Get-Spoken $words $w) {
                for ($d = 0; $d -lt $digits.Count; $d++) {
                    $skip = 0
                    if ($run.Prefix) {
                        if ($digits[$d] -cne $run.Prefix -or $d + 1 -ge $digits.Count) { continue }
                        $skip = 1
                    }
                    if ($digits[$d + $skip] -match '^\d{1,15}$' -and [long]$digits[$d + $skip] -eq $run.Value) {
                        , @($d, ($d + $skip + 1), $w, $run.End)
                    }
                }
            }
        }
    }
    $jumps = @{}
    foreach ($m in & $matches_ $a $b) { $jumps["$($m[0]),$($m[2])"] += , @($m[1], $m[3]) }
    foreach ($m in & $matches_ $b $a) { $jumps["$($m[2]),$($m[0])"] += , @($m[3], $m[1]) }

    for ($i = 0; $i -le $a.Count; $i++) {
        for ($j = 0; $j -le $b.Count; $j++) {
            $here = $cost[$i, $j]
            if ($here -eq [int]::MaxValue) { continue }
            if ($i -lt $a.Count) { $cost[($i + 1), $j] = [Math]::Min($cost[($i + 1), $j], $here + 1) }
            if ($j -lt $b.Count) { $cost[$i, ($j + 1)] = [Math]::Min($cost[$i, ($j + 1)], $here + 1) }
            if ($i -lt $a.Count -and $j -lt $b.Count) {
                $step = if ($a[$i] -ceq $b[$j]) { 0 } else { 1 }
                $cost[($i + 1), ($j + 1)] = [Math]::Min($cost[($i + 1), ($j + 1)], $here + $step)
            }
            foreach ($jump in $jumps["$i,$j"]) {
                $cost[$jump[0], $jump[1]] = [Math]::Min($cost[$jump[0], $jump[1]], $here)
            }
        }
    }
    [pscustomobject]@{ Wrong = $cost[$a.Count, $b.Count]; Of = $a.Count }
}
