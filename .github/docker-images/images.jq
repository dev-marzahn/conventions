def matches($pattern): type == "string" and test("\\A(?:" + $pattern + ")\\z");

def known_keys:
  ["name", "context", "dockerfile", "target", "build-args", "port", "health-path", "tag-suffix", "build-secret-id"];

def wrong($key; valid; $expected):
  select(has($key) and (.[$key] | valid | not))
  | "\($key) must be \($expected), not \(.[$key] | tojson)";

def image_problems:
  if type != "object" then
    "must be an object, not \(tojson)"
  else
    (keys - known_keys | .[] | "has the unknown key \(tojson)"),
    (select(has("name") | not) | "has no name"),
    wrong("name"; matches("[a-z0-9]+(?:(?:[.]|_|__|-+)[a-z0-9]+)*");
      "lowercase letters and digits, with dots, underscores or dashes only between them"),
    wrong("tag-suffix"; . == "" or matches("-[A-Za-z0-9_.-]{1,60}");
      "a dash and up to 60 letters, digits, dots, underscores or dashes"),
    wrong("context"; matches("[^-].*"); "a path"),
    wrong("dockerfile"; matches(".+"); "a path"),
    wrong("target"; matches(".+"); "the name of a stage"),
    wrong("build-args";
      type == "object"
        and all(to_entries[]; (.key | matches("[A-Za-z_][A-Za-z0-9_]*")) and (.value | type == "string"));
      "an object of argument names and strings"),
    wrong("port"; type == "number" and . == floor and . >= 1 and . <= 65535; "a number from 1 to 65535"),
    wrong("health-path"; matches("/[^\\s]*"); "a path that starts with a slash"),
    wrong("build-secret-id"; matches("[A-Za-z0-9_.-]+"); "letters, digits, dots, underscores or dashes"),
    (select(has("port") and (has("health-path") | not)) | "has a port but no health-path"),
    (select(has("health-path") and (has("port") | not)) | "has a health-path but no port")
  end;

def entry_name:
  "images[\(.key)]" + (.value | if type == "object" and has("name") then " (\("\(.name)\(."tag-suffix" // "")" | tojson))" else "" end);

def repeated:
  group_by(.value | [.name, ."tag-suffix"])[]
  | select(length > 1)
  | "\(.[1] | entry_name) has the same name and tag-suffix as \(.[0] | entry_name)";

def problems:
  if type != "array" or length == 0 then
    ["images must be a list of at least one image"]
  else
    to_entries
    | [.[] | entry_name as $entry_name | .value | image_problems | "\($entry_name) \(.)"] as $invalid
    | if $invalid != [] then $invalid else [map(.value."tag-suffix" //= "") | repeated] end
  end;

def planned($repositories):
  to_entries
  | map(.key as $id | .value | (.context // ".") as $context | {
      id: $id,
      name,
      image: "\($repositories)/\(.name)",
      "tag-suffix": (."tag-suffix" // ""),
      context: $context,
      dockerfile: (.dockerfile // "\($context)/Dockerfile"),
      target: (.target // ""),
      "build-args": (."build-args" // {}),
      port: (.port // 0),
      "health-path": (."health-path" // ""),
      "build-secret-id": (."build-secret-id" // "")
    });
