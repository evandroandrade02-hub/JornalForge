import os
import zipfile
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

# Configuração de saída
OUTPUT_DIR = "n64_scenes_3d_52"
ZIP_NAME = "JornalForge_N64_Realista_52.zip"
os.makedirs(OUTPUT_DIR, exist_ok=True)

# Resolução interna estilo Nintendo 64 (320x240) ampliada para 960x720
IW, IH = 320, 240
W, H = 960, 720

# Lista completa com os 52 nomes de arquivo e temas
SCENES = [
    ("scene_predio.png", "city_night"),
    ("scene_arranha_ceu.png", "skyscraper_night"),
    ("scene_construcao.png", "construction_day"),
    ("scene_casa_bairro.png", "suburb_dusk"),
    ("scene_trem.png", "train_track"),
    ("scene_metro.png", "subway_tunnel"),
    ("scene_arco_iris.png", "rainbow_valley"),
    ("scene_chuva.png", "rain_street"),
    ("scene_tempestade.png", "storm_highway"),
    ("scene_sol_calor.png", "sunny_desert"),
    ("scene_economia.png", "finance_bull"),
    ("scene_inflacao.png", "finance_warn"),
    ("scene_bolsa_alta.png", "trading_up"),
    ("scene_bolsa_queda.png", "trading_down"),
    ("scene_banco_cofre.png", "vault_gold"),
    ("scene_moedas_dolar.png", "currency_towers"),
    ("scene_comercio_loja.png", "plaza_shop"),
    ("scene_tecnologia.png", "cyber_core"),
    ("scene_ia_rede.png", "ai_matrix"),
    ("scene_ciberseguranca.png", "cyber_alert"),
    ("scene_celular_app.png", "tech_grid"),
    ("scene_satelite_espaco.png", "orbit_earth"),
    ("scene_rodovia.png", "highway_day"),
    ("scene_transito_engarr.png", "highway_traffic"),
    ("scene_caminhao_carga.png", "highway_cargo"),
    ("scene_aviao_aeroporto.png", "runway_sky"),
    ("scene_porto_navio.png", "ocean_port"),
    ("scene_investigacao.png", "archive_room"),
    ("scene_alerta_urgente.png", "emergency_room"),
    ("scene_documentos_arquivo.png", "data_hall"),
    ("scene_lupa_dados.png", "analytics_lab"),
    ("scene_justica_tribunal.png", "courthouse_3d"),
    ("scene_policia_seguranca.png", "patrol_night"),
    ("scene_saude.png", "med_center"),
    ("scene_hospital_ambulancia.png", "hospital_night"),
    ("scene_laboratorio_ciencia.png", "science_lab"),
    ("scene_vacina_remedio.png", "bio_lab"),
    ("scene_governo.png", "capitol_3d"),
    ("scene_congresso_votacao.png", "plenary_3d"),
    ("scene_eleicao_urna.png", "voting_hall"),
    ("scene_diplomacia_mundo.png", "globe_room"),
    ("scene_natureza.png", "forest_river"),
    ("scene_floresta_amazonia.png", "deep_jungle"),
    ("scene_rio_agua.png", "river_canyon"),
    ("scene_seca_solo.png", "drought_canyon"),
    ("scene_agricultura_campo.png", "farm_fields"),
    ("scene_energia.png", "solar_field"),
    ("scene_usina_torre.png", "power_grid"),
    ("scene_petroleo_combustivel.png", "refinery_dusk"),
    ("scene_educacao_escola.png", "campus_3d"),
    ("scene_trabalho_fabrica.png", "factory_3d"),
    ("scene_padrao.png", "news_studio_3d"),
]


def lerp_color(c1, c2, t):
    t = max(0.0, min(1.0, t))
    return tuple(int(c1[i] * (1.0 - t) + c2[i] * t) for i in range(3))


def add_texture_noise(arr, strength=7, seed=42):
    rng = np.random.default_rng(seed)
    noise = rng.integers(-strength, strength + 1, size=arr.shape, dtype=np.int16)
    return np.clip(arr.astype(np.int16) + noise, 0, 255).astype(np.uint8)


def apply_distance_fog(arr, horizon_y, fog_color, max_fog=0.72):
    h, w, _ = arr.shape
    y_idx = np.arange(h)[:, None]
    dist = np.abs(y_idx - horizon_y).astype(np.float32)
    fog_factor = np.clip(1.0 - (dist / (h * 0.45)), 0.0, max_fog)[..., None]
    fog_rgb = np.array(fog_color, dtype=np.float32)[None, None, :]
    blended = arr.astype(np.float32) * (1.0 - fog_factor) + fog_rgb * fog_factor
    return np.clip(blended, 0, 255).astype(np.uint8)


def draw_perspective_box(draw, x_center, y_base, width, height, depth, col_front, col_side, col_top):
    # Frente
    x0 = int(x_center - width / 2)
    x1 = int(x_center + width / 2)
    y0 = int(y_base - height)
    y1 = int(y_base)
    draw.rectangle([x0, y0, x1, y1], fill=col_front)

    # Lateral em perspectiva (fuga para o centro)
    dx = int(depth if x_center < IW / 2 else -depth)
    dy = int(-depth * 0.45)
    if x_center < IW / 2:
        side_pts = [(x1, y0), (x1 + dx, y0 + dy), (x1 + dx, y1 + dy), (x1, y1)]
    else:
        side_pts = [(x0, y0), (x0 + dx, y0 + dy), (x0 + dx, y1 + dy), (x0, y1)]
    draw.polygon(side_pts, fill=col_side)

    # Topo
    top_pts = [(x0, y0), (x1, y0), (x1 + dx, y0 + dy), (x0 + dx, y0 + dy)]
    draw.polygon(top_pts, fill=col_top)


def apply_n64_postprocess(img_low, seed=1):
    # 1. Textura granulada de baixa resolução (estilo N64/PS1)
    arr = np.array(img_low)
    arr = add_texture_noise(arr, strength=6, seed=seed)
    img_tex = Image.fromarray(arr)

    # 2. Upscale híbrido (simula o 3-point bilinear filtering do Reality Co-Processor do N64)
    up_bilinear = img_tex.resize((W, H), Image.Resampling.BILINEAR)
    up_nearest = img_tex.resize((W, H), Image.Resampling.NEAREST)
    blended = Image.blend(up_nearest, up_bilinear, alpha=0.55)

    # 3. Scanlines CRT sutis
    overlay = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    for y in range(0, H, 3):
        od.line([(0, y), (W, y)], fill=(0, 0, 0, 26), width=1)

    final_img = Image.alpha_composite(blended.convert("RGBA"), overlay).convert("RGB")
    return final_img


def render_scene(kind, idx):
    img = Image.new("RGB", (IW, IH))
    d = ImageDraw.Draw(img)
    horizon_y = 118

    # Paletas atmosféricas por categoria
    is_night = any(k in kind for k in ["night", "storm", "cyber", "ai", "orbit", "patrol", "refinery"])
    is_nature = any(k in kind for k in ["forest", "jungle", "river", "rainbow", "farm", "drought"])
    is_finance = any(k in kind for k in ["finance", "trading", "vault", "currency"])

    if is_night:
        sky_top, sky_bot = (8, 12, 28), (28, 38, 68)
        ground_near, ground_far = (18, 24, 38), (32, 42, 64)
        fog_col = (26, 35, 58)
    elif is_nature:
        sky_top, sky_bot = (36, 98, 168), (168, 206, 232)
        ground_near, ground_far = (28, 86, 42), (88, 134, 78)
        fog_col = (162, 196, 212)
    elif is_finance:
        sky_top, sky_bot = (12, 22, 34), (24, 48, 56)
        ground_near, ground_far = (16, 28, 36), (28, 52, 62)
        fog_col = (22, 46, 52)
    else:
        sky_top, sky_bot = (32, 76, 138), (132, 168, 204)
        ground_near, ground_far = (42, 48, 58), (88, 98, 112)
        fog_col = (126, 156, 188)

    if "drought" in kind:
        ground_near, ground_far = (138, 78, 32), (186, 132, 74)
        fog_col = (198, 158, 108)

    # Céu em degradê Gouraud
    for y in range(0, horizon_y):
        d.line([(0, y), (IW, y)], fill=lerp_color(sky_top, sky_bot, y / horizon_y))

    # Chão com perspectiva 3D
    for y in range(horizon_y, IH):
        t = (y - horizon_y) / (IH - horizon_y)
        d.line([(0, y), (IW, y)], fill=lerp_color(ground_far, ground_near, t))

    # Elementos 3D específicos por tema
    if any(k in kind for k in ["city", "skyscraper", "construction", "suburb", "hospital", "campus", "factory"]):
        # Rua em perspectiva 3D no centro
        d.polygon([(142, horizon_y), (178, horizon_y), (255, IH), (65, IH)], fill=(24, 28, 36))
        d.line([(160, horizon_y), (160, IH)], fill=(220, 180, 40), width=1)

        # Prédios 3D em perspectiva dos dois lados
        buildings = [
            (46, 195, 58, 135, 22),
            (86, 162, 44, 105, 16),
            (116, 138, 32, 76, 12),
            (274, 195, 58, 140, 22),
            (234, 162, 44, 100, 16),
            (204, 138, 32, 72, 12),
        ]
        for bx, by, bw, bh, bd in buildings:
            c_f = (44, 58, 86) if is_night else (96, 112, 136)
            c_s = (26, 36, 56) if is_night else (64, 78, 98)
            c_t = (62, 80, 114) if is_night else (128, 144, 168)
            draw_perspective_box(d, bx, by, bw, bh, bd, c_f, c_s, c_t)

            # Janelas iluminadas
            for wy in range(int(by - bh + 10), int(by - 8), 11):
                for wx in range(int(bx - bw / 2 + 6), int(bx + bw / 2 - 6), 9):
                    lit = ((wx + wy + idx) % 3 != 0) if is_night else ((wx + wy) % 4 == 0)
                    wcol = (248, 206, 86) if lit else (20, 26, 40)
                    d.rectangle([wx, wy, wx + 4, wy + 6], fill=wcol)

    elif any(k in kind for k in ["highway", "storm", "rain", "patrol", "train", "subway"]):
        # Pista / trilhos em perspectiva central
        road_col = (26, 30, 38) if is_night else (56, 62, 72)
        d.polygon([(146, horizon_y), (174, horizon_y), (295, IH), (25, IH)], fill=road_col)
        # Faixas da pista
        for y_step in range(horizon_y + 6, IH, 14):
            t = (y_step - horizon_y) / (IH - horizon_y)
            seg_h = max(2, int(6 * t))
            d.line([(160, y_step), (160, y_step + seg_h)], fill=(235, 205, 70), width=max(1, int(2 * t)))

        # Veículo 3D na pista
        draw_perspective_box(d, 132, 178, 34, 22, 12, (185, 42, 42), (120, 24, 24), (220, 75, 75))
        draw_perspective_box(d, 194, 156, 24, 16, 8, (42, 118, 185), (24, 74, 120), (75, 155, 220))

        # Chuva / raios
        if "rain" in kind or "storm" in kind:
            for rx in range(20, IW, 16):
                for ry in range(15, IH - 20, 28):
                    d.line([(rx + (idx % 7), ry), (rx - 4 + (idx % 7), ry + 14)], fill=(140, 195, 235), width=1)
        if "storm" in kind:
            d.line([(92, 24), (80, 56), (94, 56), (78, 92)], fill=(255, 245, 160), width=2)

    elif is_finance:
        # Piso quadriculado 3D (estilo sala de operações N64)
        for row in range(0, 12):
            y0 = horizon_y + int((row / 12) ** 1.5 * (IH - horizon_y))
            d.line([(0, y0), (IW, y0)], fill=(38, 72, 82), width=1)
        # Torres de gráfico 3D
        heights = [28, 46, 38, 68, 92, 118] if "down" not in kind else [118, 94, 76, 54, 38, 24]
        for i, h_val in enumerate(heights):
            bx = 62 + i * 38
            is_up = ("down" not in kind) and (i != 1)
            cf = (34, 188, 98) if is_up else (212, 52, 52)
            cs = (18, 118, 62) if is_up else (138, 28, 28)
            ct = (98, 238, 148) if is_up else (248, 112, 112)
            draw_perspective_box(d, bx, 192, 22, h_val, 10, cf, cs, ct)

    elif is_nature:
        # Rio sinuoso em perspectiva
        river_col = (34, 126, 158) if "drought" not in kind else (156, 98, 48)
        d.polygon([(152, horizon_y), (168, horizon_y), (225, IH), (95, IH)], fill=river_col)

        # Árvores low-poly em perspectiva
        tree_spots = [(48, 198, 36), (82, 164, 26), (112, 140, 18), (272, 198, 36), (238, 164, 26), (208, 140, 18)]
        for tx, ty, th in tree_spots:
            d.rectangle([tx - 2, ty - int(th * 0.3), tx + 2, ty], fill=(96, 56, 28))
            foliage = (32, 128, 54) if "drought" not in kind else (168, 122, 36)
            foliage_hi = (58, 168, 76) if "drought" not in kind else (198, 152, 54)
            d.polygon([(tx, ty - th), (tx - int(th * 0.42), ty - int(th * 0.25)), (tx, ty - int(th * 0.25))], fill=foliage_hi)
            d.polygon([(tx, ty - th), (tx + int(th * 0.42), ty - int(th * 0.25)), (tx, ty - int(th * 0.25))], fill=foliage)

        if "rainbow" in kind:
            rb_cols = [(235, 68, 68), (245, 130, 42), (248, 210, 52), (52, 198, 98), (56, 168, 238)]
            for r_i, rc in enumerate(rb_cols):
                rad = 95 - r_i * 4
                d.arc([160 - rad, horizon_y - rad + 18, 160 + rad, horizon_y + rad + 18], 180, 360, fill=rc, width=3)

    else:
        # Estúdio / Monumento / Núcleo 3D central
        draw_perspective_box(d, 160, 182, 110, 68, 18, (46, 64, 96), (28, 40, 64), (72, 96, 138))
        accent = (228, 56, 56) if "alert" in kind or "emergency" in kind else (56, 186, 238)
        d.rectangle([118, 126, 202, 168], fill=(16, 24, 38))
        d.rectangle([126, 134, 194, 144], fill=accent)
        d.rectangle([126, 150, 174, 158], fill=(242, 198, 54))

    # Aplica neblina de profundidade (Distance Fog típico de Nintendo 64)
    arr_fogged = apply_distance_fog(np.array(img), horizon_y=horizon_y, fog_color=fog_col, max_fog=0.68)
    return apply_n64_postprocess(Image.fromarray(arr_fogged), seed=idx + 10)


if __name__ == "__main__":
    for idx, (filename, kind) in enumerate(SCENES):
        scene_img = render_scene(kind, idx)
        scene_img.save(os.path.join(OUTPUT_DIR, filename))

    with zipfile.ZipFile(ZIP_NAME, "w", zipfile.ZIP_DEFLATED) as zf:
        for fname in sorted(os.listdir(OUTPUT_DIR)):
            zf.write(os.path.join(OUTPUT_DIR, fname), arcname=fname)

    print(f"Concluído: {len(SCENES)} imagens geradas em '{OUTPUT_DIR}/' e compactadas em '{ZIP_NAME}'.")
