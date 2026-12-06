"""UTC iCalendar text with RFC5545 escaping and UTF-8-safe 75-octet folding."""
from datetime import datetime, timezone


def calendar_text(events):
    def escape(value):
        return str(value or '').replace('\\', '\\\\').replace('\r\n', '\n').replace('\r', '\n').replace('\n', '\\n').replace(';', '\\;').replace(',', '\\,')

    def stamp(value):
        return datetime.fromisoformat(value).astimezone(timezone.utc).strftime('%Y%m%dT%H%M%SZ')

    lines = ['BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//LifePilot//Personal Calendar//ZH', 'CALSCALE:GREGORIAN']
    now = datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%SZ')
    for event in events:
        lines += ['BEGIN:VEVENT', f"UID:{event['uid']}@lifepilot.local", f'DTSTAMP:{now}',
                  f"DTSTART:{stamp(event['start_at'])}", f"DTEND:{stamp(event['end_at'])}",
                  f"SUMMARY:{escape(event['title'])}", f"LOCATION:{escape(event.get('location'))}", 'END:VEVENT']
    lines.append('END:VCALENDAR')
    folded = []
    for line in lines:
        part, length = '', 0
        for char in line:
            size = len(char.encode('utf-8'))
            if length + size > 75:
                folded.append(part)
                part, length = ' ', 1
            part += char
            length += size
        folded.append(part)
    return '\r\n'.join(folded) + '\r\n'
