# Tests of the counting of wrong words (air_count.ps1): pwsh tools/own_speech/air_count_test.ps1
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'air_count.ps1')
$failed = 0; $ran = 0

function Test-Count([string]$right, [string]$said, [int]$wrong, [int]$of) {
    $script:ran++
    $got = Get-Wrong $right $said
    if ($got.Wrong -ne $wrong -or $got.Of -ne $of) {
        $script:failed++
        "FAILED: '$right' / '$said': wrong $($got.Wrong)/$($got.Of), not $wrong/$of"
    }
}
function Test-Number([string]$text, [bool]$has) {
    $script:ran++
    if ((Test-HasNumber $text) -ne $has) { $script:failed++; "FAILED: has a number '$text' is not $has" }
}

# letter case, punctuation, Hebrew points, ё and е
Test-Count 'Hello, world!' 'hello world' 0 2
Test-Count 'Всё ещё идёт.' 'все еще идет' 0 3
Test-Count 'Мой чай' 'мои чаи' 2 2
Test-Count 'שָׁלוֹם עוֹלָם' 'שלום עולם' 0 2
Test-Count "don't stop" 'dont stop' 0 2
Test-Count 'צה״ל אמר' 'צה"ל אמר' 0 2
# plain errors
Test-Count 'a b c' 'a x c' 1 3
Test-Count 'a b c' 'a c' 1 3
Test-Count 'a b c' 'a b b c' 1 3
Test-Count 'a b' '' 2 2

# a number in digits equals the same number in words, both ways
Test-Count 'in 2008 he left' 'in two thousand and eight he left' 0 4
Test-Count 'in two thousand and eight he left' 'in 2008 he left' 0 7
Test-Count 'twenty-five cats' '25 cats' 0 3
Test-Count '100 men' 'a hundred men' 0 2
Test-Count '100 men' 'one hundred men' 0 2
Test-Count '2,000 people' 'two thousand people' 0 2
Test-Count '2 000 человек' 'две тысячи человек' 0 2
Test-Count 'since 1990' 'since nineteen ninety' 0 2
Test-Count 'the 20th century' 'the twentieth century' 0 3
Test-Count 'the 21st century' 'the twenty first century' 0 3
Test-Count 'в 20-м веке' 'в двадцатом веке' 0 3
Test-Count 'в 1990-х годах' 'в тысяча девятьсот девяностых годах' 0 3
Test-Count 'триста двадцать пять рублей' '325 рублей' 0 4
Test-Count 'יש 25 ילדים' 'יש עשרים וחמישה ילדים' 0 3
Test-Count 'לפני 13 שנה' 'לפני שלוש עשרה שנה' 0 3
Test-Count 'בשנת 2008' 'בשנת אלפיים ושמונה' 0 2
Test-Count 'ב-300 שקל' 'בשלוש מאות שקל' 0 3
Test-Count 'הוא בן 5' 'הוא בן חמש' 0 3
# a wrong number stays wrong
Test-Count 'in 2008' 'in two thousand nine' 3 2
Test-Count 'five cats' '6 cats' 1 2
Test-Count '15 cats' 'fifty cats' 1 2
# words against words are compared as words
Test-Count 'אחת' 'אחד' 1 1
Test-Count 'one two' 'one two' 0 2

Test-Number 'in 2008' $true
Test-Number 'twenty cats' $true
Test-Number 'שלוש שנים' $true
Test-Number 'one of them' $false
Test-Number 'כל אחד' $false
Test-Number 'no number here' $false

"$ran checks, $failed failed"
if ($failed) { exit 1 }
