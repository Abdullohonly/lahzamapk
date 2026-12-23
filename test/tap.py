# uiautomator dump ichidan ruxsat oynasining "Ruxsat berish" tugmasini topib, markazini chiqaradi
import re, sys
xml = open(sys.argv[1], encoding='utf-8', errors='ignore').read()
ids = ['permission_allow_foreground_only_button', 'permission_allow_one_time_button', 'permission_allow_button']
for rid in ids:
    m = re.search(r'resource-id="[^"]*:id/' + rid + r'"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml)
    if m:
        x1, y1, x2, y2 = map(int, m.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2)
        sys.exit(0)
print('')
