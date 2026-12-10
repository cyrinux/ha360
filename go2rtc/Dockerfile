# go2rtc + the HA360 camera client. Build from the repository root:
#   docker build -f go2rtc/Dockerfile -t ha360-go2rtc .
ARG GO2RTC_VERSION=1.10.0
FROM docker.io/alexxit/go2rtc:${GO2RTC_VERSION}

RUN apk add --no-cache libusb \
 && pip install --no-cache-dir pyusb==1.3.1

COPY hacam.py /opt/ha360/hacam.py
COPY go2rtc/run.sh /opt/ha360/run.sh

LABEL org.opencontainers.image.source="https://github.com/cyrinux/ha360" \
      org.opencontainers.image.description="go2rtc with the Huawei EnVizion 360 (CV60) USB camera client" \
      org.opencontainers.image.licenses="MIT" \
      io.hass.type="addon"

EXPOSE 1984 8554 8555
CMD ["/opt/ha360/run.sh"]
