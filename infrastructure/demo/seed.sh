#!/usr/bin/env bash
# Run with Bash on the Compose host, or use a real ADMIN access token over HTTPS.
set -euo pipefail
set +x
umask 077
cd -- "$(dirname -- "$0")"

die() { printf 'Ошибка: %s\n' "$*" >&2; exit 1; }
usage() {
    cat <<'HELP'
bash infrastructure/demo/seed.sh --bootstrap
    Локальный Compose. Создать демо-аккаунты и назначить ADMIN и SELLER в auth-db.
bash infrastructure/demo/seed.sh
    Только API. Ввести access token администратора или задать SEED_ADMIN_TOKEN.
    SEED_BASE_URL по умолчанию http://127.0.0.1:8080, SEED_SELLER_ID по умолчанию ID админа.
HELP
}

case "$*" in
    --help|-h) usage; exit 0 ;;
    --bootstrap) bootstrap=1 ;;
    '') bootstrap=0 ;;
    *) usage >&2; exit 2 ;;
esac
for tool in jq curl; do
    command -v "$tool" >/dev/null || die "Нужен $tool. См. инструкцию в README.md."
done

base=${SEED_BASE_URL:-http://127.0.0.1:8080}
base=${base%/}
if (( bootstrap )); then
    [[ $base == http://127.0.0.1:8080 ]] || die '--bootstrap работает только с локальным Gateway на 127.0.0.1:8080.'
    for tool in docker openssl; do
        command -v "$tool" >/dev/null || die "Для --bootstrap нужен $tool."
    done
elif [[ ! $base =~ ^https://[a-zA-Z0-9.-]+(:[0-9]+)?$ && ! $base =~ ^http://(localhost|127\.0\.0\.1)(:[0-9]+)?$ ]]; then
    die 'Укажи SEED_BASE_URL без пути, например https://demo.example.com. HTTP разрешён только локально.'
fi

# Native Windows jq can write CRLF even when used from Git Bash.
json() { jq -M "$@" | tr -d '\r'; }
uuid() { [[ $1 =~ ^[0-9a-fA-F]{8}-([0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}$ ]]; }

# Keep passwords and Bearer headers out of the command line and error messages.
# Call directly: response body and HTTP status are returned in reply and code.
request() {
    local method=$1 path=$2 token=${3:-} body=${4:-} allowed=${5:-} input='' raw detail
    local -a args=(-q -sS --connect-timeout 5 --max-time 40 --globoff
        -X "$method" -H 'Accept: application/json' -w $'\n%{http_code}')
    if [[ -n $token ]]; then
        [[ $token =~ ^[A-Za-z0-9_.-]+$ ]] || die 'Ожидался access token без префикса Bearer.'
        args+=(-H @-)
        input="Authorization: Bearer $token"
    fi
    if [[ -n $body ]]; then
        args+=(-H 'Content-Type: application/json')
        if [[ -z $token ]]; then
            args+=(--data-binary @-)
            input=$body
        else
            args+=(--data-binary "$body")
        fi
    fi
    raw=$(curl "${args[@]}" "$base$path" <<< "$input") || die "$method $path — проверь доступность $base."
    raw=${raw//$'\r'/}
    code=${raw##*$'\n'}
    reply=${raw%$'\n'*}
    if [[ $code != 2?? && $code != "$allowed" ]]; then
        detail=''
        if [[ $path == /api/* ]]; then
            detail=$(json -r '.detail // .message // .error // empty' <<< "$reply" 2>/dev/null || true)
        fi
        die "$method $path — HTTP $code $detail"
    fi
}

state="$HOME/.tmarketplace-demo/${base//[^[:alnum:].-]/_}"
mkdir -p "$state"
tmp=$(mktemp -d)
trap 'rm -rf -- "$tmp"' EXIT
json -e 'type == "array" and length > 0 and
    ([.[].products[].name] | length == (unique | length))' catalog.json >/dev/null ||
    die 'Проверь catalog.json и уникальность названий товаров.'
printf 'Gateway %s\n' "$base"
request GET /api/categories
categories=$reply
json -e 'type == "array"' <<< "$categories" >/dev/null || die 'Gateway не вернул список категорий.'

# Auth only registers BUYERs. Grant extra roles exclusively to newly registered
# accounts with a matching UUID and generated login in this Compose project.
grant_role() {
    local id=$1 login=$2 role=$3
    uuid "$id" || die 'Регистрация не вернула UUID.'
    docker compose -f ../docker-compose.yml exec -T auth-db \
        sh -c 'exec psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" "$@"' \
        sh -v "uid=$id" -v "login=$login" -v "role=$role" <<'SQL' >/dev/null
INSERT INTO user_roles (user_id, role_id)
SELECT u.id, r.id FROM users u CROSS JOIN roles r
WHERE u.id = :'uid'::uuid AND u.login = :'login' AND r.name = :'role'
ON CONFLICT (user_id, role_id) DO NOTHING;
SQL
}

account() {
    local role=$1 login credentials id pending="$state/$1.pending"
    login=$(json -er --arg role "$role" '.[$role].login' < "$accounts")
    credentials=$(json -ec --arg role "$role" '.[$role]' < "$accounts")
    request POST /auth/register '' "$credentials" 409
    if [[ $code == 201 && $role != BUYER ]]; then
        id=$(json -er '.id' <<< "$reply")
        uuid "$id" || die 'Регистрация не вернула UUID.'
        printf '%s\n' "$id" > "$pending"
    fi
    # Retry a failed grant only for an ID saved from a successful registration.
    if [[ -f $pending && $role != BUYER ]]; then
        grant_role "$(< "$pending")" "$login" "$role"
    fi
    request POST /auth/login '' "$credentials"
    access=$(json -er '.accessToken' <<< "$reply")
    request GET /auth/whoami "$access"
    json -e --arg login "$login" --arg role "$role" \
        '.login == $login and (.roles | index($role) != null)' <<< "$reply" >/dev/null ||
        die "У $login нет роли $role. Существующим аккаунтам роли автоматически не выдаются."
    user_id=$(json -er '.id' <<< "$reply")
    rm -f -- "$pending"
    printf '%s  %s\n' "$role" "$login"
}

if (( bootstrap )); then
    accounts="$state/accounts.json"
    if [[ ! -e $accounts ]]; then
        # Separate random passwords, generated once. Never print them to stdout.
        openssl rand -hex 60 | tr -d '\r' | json -Rce '
            select(length == 120) as $s |
            def user($role; $i): {
                login: ("demo." + $role + "." + $s[0:12] + "@example.com"),
                password: ("Tm9!" + $s[$i:($i+36)])
            };
            {ADMIN:user("admin";12), SELLER:user("seller";48), BUYER:user("buyer";84)}
        ' > "$state/accounts.tmp"
        mv "$state/accounts.tmp" "$accounts"
    fi
    printf 'Файл с паролями: %s\n' "$accounts"
    account ADMIN
    admin=$access
    account SELLER
    seller=$user_id
    actor=$access
    account BUYER
else
    admin=${SEED_ADMIN_TOKEN:-}
    if [[ -z $admin ]]; then
        read -rs -p 'Access token ADMIN без Bearer: ' admin
        printf '\n'
    fi
    request GET /auth/whoami "$admin"
    json -e '.roles | index("ADMIN") != null' <<< "$reply" >/dev/null || die 'Нужна роль ADMIN.'
    seller=${SEED_SELLER_ID:-$(json -er '.id' <<< "$reply")}
    actor=$admin
fi
uuid "$seller" || die 'Нужен UUID продавца.'

# Reuse the built-in "Электроника" root and any other matching categories.
new_categories=0
ensure_category() {
    local name=$1 parent=$2 attributes=$3 existing body
    existing=$(json -c --arg name "$name" 'first(.[] | select(.name == $name)) // null' <<< "$categories")
    if [[ $existing != null ]]; then
        json -e --argjson parent "$parent" '.parentId == $parent' <<< "$existing" >/dev/null ||
            die "Категория «$name» уже существует в другом разделе."
        category_id=$(json -er '.id' <<< "$existing")
    else
        body=$(json -cn --arg name "$name" --argjson parent "$parent" --argjson attrs "$attributes" \
            '{name:$name, parentId:$parent, attributes:$attrs}')
        request POST /api/categories "$admin" "$body"
        category_id=$(json -er '.id' <<< "$reply")
        categories=$(json -c --argjson item "$reply" '. + [$item]' <<< "$categories")
        new_categories=$((new_categories+1))
    fi
    uuid "$category_id" || die "Некорректный ID категории «$name»."
}

json -c '.[]' catalog.json > "$tmp/groups"
while IFS= read -r group; do
    parent=$(json -r '.parent' <<< "$group")
    leaf=$(json -r '.category' <<< "$group")
    ensure_category "$parent" null '[]'
    attrs=$(json -c '[
        {name:"Бренд",type:"STRING",required:true},
        {name:"Цвет",type:"STRING",required:true},
        {name:.metric,type:"INTEGER",unit:.unit,required:true}
    ]' <<< "$group")
    ensure_category "$leaf" "\"$category_id\"" "$attrs"
    json -c --arg seller "$seller" --arg cat "$category_id" '
        .metric as $metric | .products[] |
        {target:(.target // "PUBLISHED"), draft:{
            sellerId:$seller, categoryId:$cat, name, description, price, stock,
            attributes:{"Бренд":.brand,"Цвет":.color,($metric):.value}
        }}' <<< "$group" >> "$tmp/items"
done < "$tmp/groups"

# The public endpoint is paged and only lists published products. Remember
# draft IDs immediately, before any subsequent moderation request can fail.
journal="$state/$seller.json"
if [[ ! -e $journal ]]; then printf '{}\n' > "$journal"; fi
remember() {
    json -c --arg name "$name" --arg id "$id" --argjson done "$1" \
        '.[$name] = {id:$id,done:$done}' < "$journal" > "$journal.tmp"
    mv "$journal.tmp" "$journal"
}

page=0
while true; do
    request GET "/api/products?size=100&page=$page"
    json -e '.content | type == "array"' <<< "$reply" >/dev/null || die 'Не удалось прочитать список товаров.'
    json -c --arg seller "$seller" '.content[] | select(.sellerId == $seller)' <<< "$reply" >> "$tmp/public"
    pages=$(json -er '(.totalPages // .page.totalPages) | numbers' <<< "$reply")
    page=$((page+1))
    (( page < pages )) || break
done

created=0
skipped=0
resumed=0
while IFS= read -r item; do
    name=$(json -er '.draft.name' <<< "$item")
    draft=$(json -ec '.draft' <<< "$item")
    target=$(json -er '.target' <<< "$item")
    case "$target" in
        PUBLISHED|PENDING_MODERATION|DRAFT) ;;
        *) die "Неизвестный целевой статус $target у «$name»." ;;
    esac
    entry=$(json -c --arg name "$name" '.[$name] // null' < "$journal")
    id=$(json -r '.id // empty' <<< "$entry")
    if [[ -n $id ]]; then
        uuid "$id" || die "Повреждён ID в $journal."
        request GET "/api/products/$id" "$admin" '' 404
        if [[ $code == 404 ]]; then
            id=''
        elif ! json -e --argjson d "$draft" \
            '.sellerId == $d.sellerId and .categoryId == $d.categoryId and .name == $d.name' <<< "$reply" >/dev/null; then
            die "Карточка $id отличается от «$name». Проверь $journal."
        elif json -e '.done' <<< "$entry" >/dev/null; then
            skipped=$((skipped+1))
            continue
        else
            resumed=$((resumed+1))
        fi
    fi
    if [[ -z $id ]]; then
        found=$(json -sr --argjson d "$draft" \
            'first(.[] | select(.categoryId == $d.categoryId and .name == $d.name) | .id) // empty' < "$tmp/public")
        if [[ -n $found ]]; then
            skipped=$((skipped+1))
            continue
        fi
        printf 'Создаю «%s»\n' "$name"
        request POST /api/products/drafts "$actor" "$draft"
        id=$(json -er '.id' <<< "$reply")
        uuid "$id" || die "Не получен ID черновика «$name»."
        remember false
        created=$((created+1))
    fi
    status=$(json -er '.status' <<< "$reply")
    while [[ $status != "$target" ]]; do
        case "$status/$target" in
            DRAFT/PUBLISHED|DRAFT/PENDING_MODERATION)
                action=submit-for-moderation; token=$actor; expected=PENDING_MODERATION ;;
            PENDING_MODERATION/PUBLISHED)
                action=approve; token=$admin; expected=APPROVED ;;
            APPROVED/PUBLISHED)
                action=publish; token=$actor; expected=PUBLISHED ;;
            *) die "У «$name» статус $status. Переход к $target не выполнялся." ;;
        esac
        request POST "/api/products/$id/$action" "$token"
        status=$(json -er '.status' <<< "$reply")
        [[ $status == "$expected" ]] || die "После $action получили $status вместо $expected."
    done
    remember true
    printf '  %s  %s  %s\n' "$status" "$name" "$id"
done < "$tmp/items"

printf 'Новых категорий: %d. Товаров создано: %d, продолжено: %d, пропущено: %d.\n' \
    "$new_categories" "$created" "$resumed" "$skipped"
printf 'Журнал: %s\nПоисковый индекс обновляется асинхронно.\n' "$journal"
